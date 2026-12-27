-- Bloomit database schema, run once on an empty database (docker compose does it on the first start)

CREATE TYPE provider_type AS ENUM ('email', 'google');
CREATE TYPE habit_type AS ENUM ('steps', 'water', 'nutrition', 'sleep', 'fasting', 'breathing');
CREATE TYPE tree_species AS ENUM ('oak', 'cherry', 'maple', 'jacaranda');
CREATE TYPE tree_decor AS ENUM ('meadow', 'mountain', 'seaside', 'forest', 'winter');
CREATE TYPE subscription_state AS ENUM ('pending', 'active', 'grace_period', 'on_hold', 'paused', 'canceled', 'expired');

CREATE TABLE users (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email text,
    password_hash text,
    display_name text NOT NULL CHECK (char_length(display_name) BETWEEN 1 AND 40),
    timezone text NOT NULL DEFAULT 'UTC',
    onboarding_done boolean NOT NULL DEFAULT false,
    walker_type text CHECK (walker_type IN ('occasional', 'regular', 'hiker', 'sporty')),
    walk_frequency text CHECK (walk_frequency IN ('daily', 'three_to_five', 'one_to_two', 'rarely')),
    main_goal text CHECK (main_goal IN ('lose_weight', 'stay_active', 'endurance', 'less_stress')),
    fitness_level text CHECK (fitness_level IN ('beginner', 'intermediate', 'advanced')),
    tree_species tree_species NOT NULL DEFAULT 'oak',
    tree_decor tree_decor NOT NULL DEFAULT 'meadow',
    terms_accepted_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX users_email_lower_key ON users (lower(email)) WHERE email IS NOT NULL;

CREATE TABLE auth_provider (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    provider provider_type NOT NULL,
    provider_uid text NOT NULL,
    PRIMARY KEY (provider, provider_uid)
);

CREATE INDEX auth_provider_user_id_idx ON auth_provider (user_id);

-- One refresh token is one session (one device), only the SHA-256 hash is stored
-- Each refresh revokes the old token and creates a new one
CREATE TABLE refresh_token (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash text NOT NULL UNIQUE,
    device_name text,
    expires_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    revoked_at timestamptz
);

CREATE INDEX refresh_token_user_id_idx ON refresh_token (user_id);

-- Missing rows mean the default settings: steps and water active, premium habits inactive
CREATE TABLE habit_setting (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    habit habit_type NOT NULL,
    active boolean NOT NULL,
    goal double precision NOT NULL CHECK (goal > 0),
    PRIMARY KEY (user_id, habit)
);

-- validated is computed by the API when the day is written, with the goals of that moment
CREATE TABLE daily_record (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    day date NOT NULL,
    steps double precision CHECK (steps >= 0),
    water double precision CHECK (water >= 0),
    nutrition double precision CHECK (nutrition >= 0),
    sleep double precision CHECK (sleep >= 0),
    fasting double precision CHECK (fasting >= 0),
    breathing double precision CHECK (breathing >= 0),
    validated boolean NOT NULL DEFAULT false,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, day)
);

CREATE TABLE subscription (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    platform text NOT NULL,
    product_id text NOT NULL,
    base_plan_id text,
    purchase_token text UNIQUE,
    state subscription_state NOT NULL,
    expires_at timestamptz NOT NULL,
    auto_renewing boolean NOT NULL DEFAULT false,
    checked_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE duo (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now()
);

-- The primary key on user_id keeps a user in one duo at most
CREATE TABLE duo_member (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    duo_id BIGINT NOT NULL REFERENCES duo(id) ON DELETE CASCADE,
    joined_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX duo_member_duo_id_idx ON duo_member (duo_id);

-- Invite codes are short, so only their hash is stored and they expire after 48 hours
CREATE TABLE duo_invite (
    code_hash text PRIMARY KEY,
    inviter_id BIGINT NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    expires_at timestamptz NOT NULL
);

-- Admin panel. The API also creates these tables at its first admin request (admin/AdminRepository.kt)

CREATE TABLE admin_user (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email text NOT NULL,
    password_hash text NOT NULL,
    -- TOTP secret encrypted with AES-256-GCM (key ADMIN_SECRET_KEY, never in the database)
    totp_secret text NOT NULL,
    -- Last used time step: a code can't be used twice
    totp_last_step bigint NOT NULL DEFAULT 0,
    failed_attempts integer NOT NULL DEFAULT 0,
    locked_until timestamptz,
    disabled boolean NOT NULL DEFAULT false,
    last_login_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX admin_user_email_lower_key ON admin_user (lower(email));

-- Only the SHA-256 hash of the session cookie is stored
CREATE TABLE admin_session (
    token_hash text PRIMARY KEY,
    admin_id BIGINT NOT NULL REFERENCES admin_user(id) ON DELETE CASCADE,
    csrf_token text NOT NULL,
    ip text,
    user_agent text,
    created_at timestamptz NOT NULL DEFAULT now(),
    last_seen_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL
);

CREATE INDEX admin_session_admin_id_idx ON admin_session (admin_id);

CREATE TABLE admin_audit (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    admin_id BIGINT REFERENCES admin_user(id) ON DELETE SET NULL,
    admin_email text,
    action text NOT NULL,
    target_user_id BIGINT,
    details text,
    ip text,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX admin_audit_target_idx ON admin_audit (target_user_id);
