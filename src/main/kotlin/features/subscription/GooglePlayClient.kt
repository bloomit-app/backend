package features.subscription

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.config.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyFactory
import java.security.interfaces.RSAPrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Clock
import java.time.Instant
import java.util.Base64

/** Checks Google Play subscriptions with a service account (Google Play Developer API) */

interface PlayStoreVerifier {
    val enabled: Boolean
    suspend fun fetch(purchaseToken: String): PlaySubscription?
    suspend fun acknowledge(productId: String, purchaseToken: String)
}

class PlayStoreUnavailableException(message: String) : RuntimeException(message)

data class GooglePlayConfig(
    val packageName: String,
    val productId: String,
    val serviceAccountFile: String?,
    val devGrantEnabled: Boolean,
) {
    companion object {
        fun from(config: ApplicationConfig) = GooglePlayConfig(
            packageName = config.property("google-play.package-name").getString(),
            productId = config.property("google-play.product-id").getString(),
            serviceAccountFile = config.propertyOrNull("google-play.service-account-file")?.getString()?.ifBlank { null },
            devGrantEnabled = config.propertyOrNull("google-play.dev-grant-enabled")?.getString()?.toBoolean() ?: false,
        )
    }
}

@Serializable
private data class ServiceAccount(
    @SerialName("client_email") val clientEmail: String,
    @SerialName("private_key") val privateKey: String,
    @SerialName("token_uri") val tokenUri: String = "https://oauth2.googleapis.com/token",
)

@Serializable
private data class AccessTokenAnswer(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresIn: Long,
)

class GooglePlayClient(
    private val http: HttpClient,
    private val config: GooglePlayConfig,
    private val clock: Clock = Clock.systemUTC(),
) : PlayStoreVerifier {
    private val json = Json { ignoreUnknownKeys = true }
    private val account: ServiceAccount? = config.serviceAccountFile?.let { path ->
        json.decodeFromString(ServiceAccount.serializer(), File(path).readText())
    }
    private val privateKey: RSAPrivateKey? = account?.let { parsePrivateKey(it.privateKey) }

    private val tokenLock = Mutex()
    private var cachedToken: String? = null
    private var cachedTokenExpiry: Instant = Instant.EPOCH

    override val enabled: Boolean get() = account != null

    override suspend fun fetch(purchaseToken: String): PlaySubscription? = network {
        val url = "$API/applications/${config.packageName}/purchases/subscriptionsv2/tokens/${purchaseToken.encodeURLPathPart()}"
        val token = accessToken()
        val response = http.get(url) { bearerAuth(token) }
        when {
            response.status.isSuccess() -> PlayParsing.parse(response.bodyAsText())
            response.status == HttpStatusCode.NotFound || response.status == HttpStatusCode.Gone ||
                response.status == HttpStatusCode.BadRequest -> null
            else -> throw PlayStoreUnavailableException("Google Play answered ${response.status}")
        }
    }

    override suspend fun acknowledge(productId: String, purchaseToken: String) = network {
        val url = "$API/applications/${config.packageName}/purchases/subscriptions/" +
            "${productId.encodeURLPathPart()}/tokens/${purchaseToken.encodeURLPathPart()}:acknowledge"
        val token = accessToken()
        val response = http.post(url) {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("{}")
        }
        if (!response.status.isSuccess()) throw PlayStoreUnavailableException("Acknowledge failed: ${response.status}")
    }

    // Network errors become PlayStoreUnavailableException, so callers can keep the stored state
    private suspend fun <T> network(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: PlayStoreUnavailableException) {
        throw e
    } catch (e: Exception) {
        throw PlayStoreUnavailableException("Google Play unreachable: ${e.message}")
    }

    private suspend fun accessToken(): String = tokenLock.withLock {
        val now = clock.instant()
        cachedToken?.takeIf { now.isBefore(cachedTokenExpiry) }?.let { return@withLock it }

        val serviceAccount = account ?: throw PlayStoreUnavailableException("No Google Play service account")
        val assertion = JWT.create()
            .withIssuer(serviceAccount.clientEmail)
            .withAudience(serviceAccount.tokenUri)
            .withClaim("scope", SCOPE)
            .withIssuedAt(now)
            .withExpiresAt(now.plusSeconds(3600))
            .sign(Algorithm.RSA256(null, privateKey))

        val response = http.submitForm(
            url = serviceAccount.tokenUri,
            formParameters = parameters {
                append("grant_type", "urn:ietf:params:oauth:grant-type:jwt-bearer")
                append("assertion", assertion)
            },
        )
        if (!response.status.isSuccess()) throw PlayStoreUnavailableException("Google OAuth answered ${response.status}")

        val answer = json.decodeFromString(AccessTokenAnswer.serializer(), response.bodyAsText())
        cachedToken = answer.accessToken
        // Renewed one minute before it really expires
        cachedTokenExpiry = now.plusSeconds(answer.expiresIn - 60)
        answer.accessToken
    }

    private companion object {
        const val API = "https://androidpublisher.googleapis.com/androidpublisher/v3"
        const val SCOPE = "https://www.googleapis.com/auth/androidpublisher"

        fun parsePrivateKey(pem: String): RSAPrivateKey {
            val base64 = pem
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("\\s".toRegex(), "")
            val spec = PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64))
            return KeyFactory.getInstance("RSA").generatePrivate(spec) as RSAPrivateKey
        }
    }
}
