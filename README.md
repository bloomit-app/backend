![Bloomit API. Tes habitudes font pousser ton arbre.](assets/banner.png)

# Bloomit API

API REST de l'app Android Bloomit : des habitudes quotidiennes (pas, eau, sommeil, etc.) qui font pousser un arbre. L'API gère les comptes, la synchronisation cloud des journées, la progression de l'arbre, les statistiques, l'abonnement Premium Google Play et l'Arbre Duo.

## Sommaire

- [Fonctionnalités](#fonctionnalités)
- [Gratuit et Premium](#gratuit-et-premium)
- [Stack](#stack)
- [APIs externes](#apis-externes)
- [Configuration chez des tiers](#configuration-chez-des-tiers)
- [Installation](#installation)
- [Lancement](#lancement)
- [Tests](#tests)
- [Architecture](#architecture)
- [Endpoints](#endpoints)
- [Docker et déploiement](#docker-et-déploiement)
- [Licence](#licence)

## Fonctionnalités

- **Comptes** : inscription par e-mail et mot de passe (8 à 128 caractères, hashé en Argon2id, refusé s'il figure dans une fuite connue grâce à Have I Been Pwned, avec repli hors ligne sur `common-passwords.txt`). L'inscription ouvre directement une session.
- **Connexion Google** : vérification locale de l'ID token Google (clés publiques JWKS). La première connexion crée le compte si `termsAccepted = true`. Un e-mail déjà utilisé par un compte mot de passe n'est jamais lié automatiquement.
- **Sessions** : access token JWT HS256 (15 min) et refresh token (30 jours, stocké haché, à usage unique). Réutiliser un ancien refresh token ferme toutes les sessions du compte. La révocation est vérifiée dans Redis à chaque requête.
- **Profil** : nom affiché, fuseau horaire, réponses du questionnaire de départ, espèce et décor de l'arbre (autres que chêne et prairie réservés au Premium). Suppression complète du compte.
- **Habitudes** : pas et eau (gratuits), alimentation, sommeil, jeûne et cohérence cardiaque (Premium). Objectif réglable dans une plage fixe, au moins une habitude active.
- **Journées** : envoi d'une journée ou d'un lot (400 max). Les valeurs sont fusionnées par habitude et le serveur décide si la journée est validée.
- **Arbre** : série, meilleure série, jours de croissance, jours manqués, stade (graine, pousse, jeune plant, jeune arbre, arbre, arbre en fleurs) et santé, avec les mêmes règles que l'app.
- **Statistiques** : moyenne, meilleur jour, objectifs atteints par habitude, score bien-être sur 1 à 365 jours, et score de la période précédente pour la tendance.
- **Premium** : vérification des achats Google Play côté serveur (Google Play Developer API), acquittement automatique, contrôle du compte (`obfuscatedAccountId`), nouvelle vérification paresseuse toutes les 12 h.
- **Arbre Duo** : code d'invitation à 6 caractères (48 h, usage unique, stocké haché), progression du partenaire et arbre commun qui ne pousse que les jours validés par les deux.
- **Exploitation** : `/health`, `/ready` (PostgreSQL et Redis), Swagger UI optionnel, rate limiting par client, `X-Request-Id` dans les logs, erreurs au format *problem details*, jobs de nettoyage (refresh tokens, invitations expirées, duos incomplets).

## Gratuit et Premium

Comme prévu dans l'app, un utilisateur gratuit garde ses journées **sur son téléphone**. Le compte est facultatif : il sert à garder son profil et ses réglages, et à passer Premium.

| Fonction | Gratuit | Premium |
|---|---|---|
| Compte, profil, habitudes | oui | oui |
| Pas et eau | oui | oui |
| Alimentation, sommeil, jeûne, cohérence cardiaque | non | oui |
| Autres espèces et décors | non | oui |
| Synchronisation cloud des journées, progression et statistiques serveur | non | oui |
| Créer un Arbre Duo | non | oui |
| Rejoindre un Arbre Duo | oui | oui |

Un membre gratuit d'un duo a accès à la synchronisation tant que son partenaire est Premium (champ `syncEnabled` de `GET /me`).

## Stack

| Élément | Version |
|---|---|
| Kotlin | 2.4.20 (JDK toolchain 21) |
| Ktor (serveur et client) | 3.6.1 |
| Exposed sur R2DBC | 1.5.0 |
| PostgreSQL | 16 (driver r2dbc-postgresql 1.1.3) |
| Redis | 7 (client Lettuce 7.9.0) |
| Argon2 | argon2-jvm 2.12 |
| JWT | auth0 java-jwt et jwks-rsa (via ktor-server-auth-jwt) |
| Gradle | 9.8.2 |
| Docker | eclipse-temurin 25 |

## APIs externes

Toutes sont gratuites.

| API | Utilisation | Obligatoire |
|---|---|---|
| Google Sign-In (clés JWKS `googleapis.com/oauth2/v3/certs`) | Vérifier les ID tokens Google | Non : sans `GOOGLE_WEB_CLIENT_ID`, la connexion Google répond 503 |
| Google Play Developer API (`androidpublisher` v3, `subscriptionsv2`) | Vérifier et acquitter les abonnements Premium | Non : sans compte de service, l'achat répond 503 `billing_unavailable` |
| Have I Been Pwned, Pwned Passwords (range API) | Refuser les mots de passe qui ont fuité (seuls les 5 premiers caractères du hash SHA-1 partent) | Non : repli hors ligne si injoignable |

Côté app, Health Connect (lecture locale des pas, de l'eau et du sommeil) et Play Billing ne passent pas par ce serveur.

## Configuration chez des tiers

### 1. Google Cloud : connexion Google

1. Ouvrir <https://console.cloud.google.com>, créer un projet (ex. `bloomit`).
2. *APIs et services* puis *Écran de consentement OAuth* : type **Externe**, nom de l'app, e-mail d'assistance, domaines si besoin. Les scopes `openid`, `email` et `profile` suffisent.
3. *Identifiants* puis *Créer des identifiants* puis *ID client OAuth* :
   - un client **Application Web** (aucune URL à remplir) : son ID est `GOOGLE_WEB_CLIENT_ID` côté serveur, et `bloomit.googleWebClientId` côté app ;
   - un client **Android** avec le package `com.bloomit.android` et l'empreinte SHA-1 du certificat de signature. Pour la clé de debug : `./gradlew signingReport` dans le projet Android. Ajouter aussi la SHA-1 de la clé de signature Play (Play Console, *Intégrité de l'application*). Ce client n'a pas d'ID à copier, il autorise seulement l'app.

### 2. Play Console : abonnement Premium

1. Créer l'app `com.bloomit.android` dans <https://play.google.com/console> et envoyer un premier build (test interne) contenant la librairie Billing.
2. *Monétiser* puis *Produits* puis *Abonnements* : créer l'abonnement `bloomit_premium` avec deux forfaits de base, `monthly` (renouvellement mensuel) et `yearly` (annuel). Les activer.
3. *Configuration* puis *Testeurs de licence* : ajouter les comptes Google de test (achats gratuits et renouvellements accélérés).

### 3. Compte de service Google Play (vérification des achats)

1. Dans Google Cloud, activer **Google Play Android Developer API**.
2. *IAM et administration* puis *Comptes de service* : créer un compte (ex. `bloomit-play`), sans rôle Cloud, puis *Clés* puis *Ajouter une clé* au format JSON. Garder ce fichier secret, ne jamais le committer.
3. Dans la Play Console, *Utilisateurs et autorisations* puis *Inviter des utilisateurs* : coller l'e-mail du compte de service et lui donner sur l'app les droits **Afficher les données financières** et **Gérer les commandes et les abonnements**.
4. Côté serveur : `GOOGLE_PLAY_SERVICE_ACCOUNT_FILE=/chemin/vers/cle.json`. Les droits peuvent mettre jusqu'à 24 h à s'appliquer.

### 4. Health Connect (app)

Les permissions de lecture (pas, hydratation, sommeil) sont déclarées dans l'app. Avant la publication, remplir dans la Play Console la déclaration *Health Connect* (*Contenu de l'application*) en expliquant l'usage de chaque donnée, et publier la politique de confidentialité.

## Installation

Prérequis : JDK 21 ou plus (Gradle télécharge le JDK 21 si besoin), Docker pour PostgreSQL et Redis.

```bash
git clone <url-du-repo> bloomit-api
cd bloomit-api
cp .env.example .env
```

Remplir `.env`, au minimum `JWT_SECRET` (`openssl rand -base64 64`). Toutes les variables sont décrites dans `.env.example`.

| Variable | Rôle | Défaut |
|---|---|---|
| `PORT` | Port HTTP | `8080` |
| `SWAGGER_ENABLED` | Swagger UI sur `/openapi` | `false` |
| `TRUST_PROXY_HEADERS` | Lire `X-Forwarded-For` (seulement derrière un reverse proxy) | `false` |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | PostgreSQL en R2DBC | `r2dbc:postgresql://localhost:5432/bloomit`, `postgres`, `postgres` |
| `REDIS_URL` | Redis | `redis://localhost:6379` |
| `JWT_SECRET` | Secret HS256, 32 octets minimum | obligatoire |
| `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_REALM` | Claims et realm | `https://bloomit.app/`, `bloomit-app`, `Bloomit API` |
| `JWT_ACCESS_TOKEN_MINUTES` | Durée de l'access token | `15` |
| `GOOGLE_WEB_CLIENT_ID` | Client Web Google | vide (connexion Google coupée) |
| `GOOGLE_PLAY_PACKAGE_NAME` | Package Android | `com.bloomit.android` |
| `GOOGLE_PLAY_PRODUCT_ID` | ID de l'abonnement | `bloomit_premium` |
| `GOOGLE_PLAY_SERVICE_ACCOUNT_FILE` | Clé JSON du compte de service | vide (achats coupés) |
| `GOOGLE_PLAY_DEV_GRANT` | Premium gratuit 30 jours sur `/me/subscription/dev-grant` (tests locaux uniquement) | `false` |

Démarrer PostgreSQL et Redis :

```bash
docker compose up -d
```

Le schéma `database/init.sql` est appliqué au premier démarrage du conteneur PostgreSQL. Pour le rejouer : `docker compose down -v` puis `docker compose up -d`.

## Lancement

Exporter les variables de `.env` puis lancer le serveur depuis le même shell.

macOS, Linux, Git Bash :

```bash
set -a; . ./.env; set +a
./gradlew run
```

Windows PowerShell :

```powershell
Get-Content .env | Where-Object { $_ -match '^[A-Za-z_][A-Za-z0-9_]*=' } | ForEach-Object { $n, $v = $_ -split '=', 2; Set-Item "env:$n" $v.Trim('"') }
.\gradlew.bat run
```

Vérification :

```bash
curl http://localhost:8080/health
curl -i http://localhost:8080/ready
```

Premier appel :

```bash
curl -X POST http://localhost:8080/api/v1/users -H 'Content-Type: application/json' \
  -d '{"email":"lea@example.com","password":"a-long-garden-passphrase","displayName":"Lea","termsAccepted":true,"timezone":"Europe/Brussels"}'

curl http://localhost:8080/api/v1/me -H "Authorization: Bearer <accessToken>"
```

Pour tester les routes Premium en local : `GOOGLE_PLAY_DEV_GRANT=true`, puis `POST /api/v1/me/subscription/dev-grant`.

Swagger UI (si `SWAGGER_ENABLED=true`) : <http://localhost:8080/openapi>, à partir de `src/main/resources/documentation.yaml`.

Postman : importer `postman/Bloomit.postman_collection.json`. Lancer *Users / Register* ou *Sessions / Login* d'abord : les tokens sont enregistrés dans les variables de la collection et rafraîchis automatiquement avant chaque appel.

## Tests

```bash
./gradlew test
```

Les tests sont dans `src/test/kotlin/`, en miroir des packages. Ils ne demandent ni PostgreSQL, ni Redis, ni variables d'environnement.

| Zone | Ce qui est vérifié |
|---|---|
| `security/` | tokens aléatoires et hash, JWT (expiré, audience, émetteur, signature, `alg: none`, `sid` absent), Argon2id, révocation |
| `features/auth/google/` | ID token Google : signature, algorithme, audience, expiration, e-mail non vérifié, clé inconnue, panne de Google |
| `features/users/validators/` | inscription (e-mail, mot de passe, nom, CGU, fuseau) et modification du profil |
| `features/habits/` | habitudes par défaut, plages d'objectifs, habitudes Premium masquées, validation d'une journée |
| `features/days/` | dates acceptées, valeurs refusées (inconnues, négatives, trop hautes) |
| `features/progress/` | série, croissance, flétrissement, pénalité, stades |
| `features/stats/` | moyennes, objectifs atteints, score bien-être et tendance |
| `features/duo/` | codes d'invitation lisibles et normalisés |
| `features/subscription/` | lecture des réponses Google Play, états, forfaits |
| `database/`, `common/` | erreurs SQL, types d'erreur de l'API, parsing des dates et fuseaux |

Pas encore couverts : les services qui utilisent un repository concret et les routes HTTP (il faudrait une base de test, par exemple Testcontainers).

## Architecture

Point d'entrée : `io.ktor.server.netty.EngineMain` charge `application.yaml`, qui démarre `Application.module()`. Les dépendances sont câblées à la main dans `plugins/Routing.kt`.

```
src/main/kotlin/
  Application.kt        installe les plugins dans l'ordre
  plugins/              sécurité JWT, rate limits, erreurs, sérialisation, logs, Swagger, Redis, routing
  features/             une feature = Routes, Service, Repository
    auth/               sessions, connexion Google, refresh tokens
    users/              inscription, profil, suppression du compte
    habits/             réglages et règles des habitudes
    days/               journées synchronisées
    progress/           calcul de l'arbre
    stats/              statistiques
    subscription/       Premium Google Play, accès à la synchronisation
    duo/                Arbre Duo et codes d'invitation
  database/             connexion R2DBC et tables Exposed (miroir de database/init.sql)
  security/             JWT, Argon2, hash des tokens, révocation Redis, fuites de mots de passe
  jobs/                 nettoyage toutes les 6 h
  common/               erreurs, parsing, version
```

- **Base** : `users`, `auth_provider`, `refresh_token`, `habit_setting`, `daily_record` (une ligne par jour et par utilisateur, une colonne par habitude), `subscription`, `duo`, `duo_member`, `duo_invite`. Le schéma de référence est `database/init.sql`.
- **Redis** : uniquement la liste des sessions révoquées. S'il tombe, les requêtes passent (la session reste limitée par la durée de l'access token).
- **Authentification** : `Authorization: Bearer <accessToken>`. Le JWT porte `sub` (id utilisateur) et `sid` (id de session).
- **Rate limiting** : par adresse IP pour les routes publiques, par token pour les routes connectées. Dépassement : `429 rate_limited`.
- **Fuseau horaire** : le jour courant d'un utilisateur est calculé dans son fuseau (`timezone` du profil), comme sur le téléphone.

## Endpoints

Préfixe `/api/v1` sauf pour les trois premières routes. JWT = en-tête `Authorization: Bearer <accessToken>` requis. Sync = Premium, ou duo avec un partenaire Premium.

| Méthode | Chemin | Auth | Description | Limite |
|---|---|---|---|---|
| GET | `/` | non | Nom et version | global |
| GET | `/health` | non | `OK` | global |
| GET | `/ready` | non | 200 si PostgreSQL et Redis répondent | global |
| POST | `/users` | non | Inscription, renvoie tokens et profil (201) | 5/min |
| POST | `/sessions` | non | Connexion e-mail, renvoie tokens et profil (201) | 5/min |
| POST | `/sessions/refresh` | non | Nouveaux tokens | 20/min |
| POST | `/sessions/logout` | non | Ferme la session du refresh token (204) | 20/min |
| DELETE | `/sessions/current` | JWT | Ferme la session courante (204) | global |
| POST | `/auth/google` | non | Connexion ou création avec Google | 20/min |
| GET | `/me` | JWT | Profil, Premium, `syncEnabled`, `billingAccountId` | 60/min |
| PATCH | `/me` | JWT | Modifie le profil et l'arbre | 30/min |
| DELETE | `/me` | JWT | Supprime le compte (204) | 30/min |
| GET | `/me/habits` | JWT | Habitudes, objectifs et plages | 60/min |
| PUT | `/me/habits/{habit}` | JWT | Active, désactive ou change l'objectif | 30/min |
| GET | `/me/days?from=&to=` | JWT, Sync | Journées synchronisées | 60/min |
| PUT | `/me/days` | JWT, Sync | Envoi d'un lot de journées | 60/min |
| PUT | `/me/days/{date}` | JWT, Sync | Envoi d'une journée | 60/min |
| GET | `/me/progress` | JWT, Sync | Progression de l'arbre | 60/min |
| GET | `/me/stats?days=` | JWT, Sync | Statistiques sur 1 à 365 jours | 60/min |
| GET | `/me/subscription` | JWT | Statut Premium | 60/min |
| POST | `/me/subscription/google-play` | JWT | Enregistre un achat Google Play | 10/min |
| POST | `/me/subscription/dev-grant` | JWT | Premium de test (si activé) | 10/min |
| GET | `/me/duo` | JWT | Partenaire et arbre commun | 60/min |
| POST | `/me/duo/invites` | JWT, Premium | Crée un code (201) | 10 / 10 min |
| DELETE | `/me/duo/invites` | JWT | Annule le code (204) | 10 / 10 min |
| POST | `/me/duo/join` | JWT | Rejoint un duo avec un code | 10 / 10 min |
| DELETE | `/me/duo` | JWT | Quitte le duo (204) | 30/min |

Une limite globale de 300 requêtes par minute et par IP s'ajoute à tout.

## Docker et déploiement

Le `Dockerfile` compile un fat JAR (`./gradlew buildFatJar`) et l'exécute sur `eclipse-temurin:25-jre` avec un utilisateur sans droits root.

```bash
docker build -t bloomit-api .
docker run --env-file .env -p 8080:8080 bloomit-api
```

Dans un conteneur, `localhost` dans `DB_URL` ou `REDIS_URL` désigne le conteneur lui-même : utiliser le nom du service ou l'IP de l'hôte. Monter la clé du compte de service en lecture seule (par exemple `-v ./google-play.json:/run/secrets/google-play.json:ro`).

Sous Windows, cloner avec des fins de ligne LF, sinon le build échoue sur `./gradlew: not found` :

```bash
git clone -c core.autocrlf=input <url-du-repo>
```

CI (`.github/workflows/deploy-image.yml`) : les tests tournent sur chaque push et pull request. Sur `main`, l'image est ensuite publiée sur `ghcr.io/<owner>/<repo>:dev` et `:<sha>`, puis un déploiement est lancé en SSH (secrets `DEPLOY_SSH_KEY`, `DEPLOY_HOST`, `DEPLOY_KNOWN_HOSTS`).

En production, placer l'API derrière un reverse proxy HTTPS (Caddy, Nginx, Traefik) et mettre `TRUST_PROXY_HEADERS=true`.

## Licence

[MIT](LICENSE), 2026 Bloomit.
