-- identity module: users, roles, broker profiles, OTP challenges, refresh tokens
-- (docs/database-design.md "identity"). Cross-module ids (city, media) carry no FK.

CREATE TABLE users (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    public_id           CHAR(26)        NOT NULL,
    phone               VARCHAR(16)     NULL,
    phone_verified_at   DATETIME(6)     NULL,
    email               VARCHAR(254)    NULL,
    email_verified_at   DATETIME(6)     NULL,
    password_hash       VARCHAR(255)    NULL,
    full_name           VARCHAR(100)    NULL,
    avatar_media_id     BIGINT UNSIGNED NULL,
    preferred_city_id   BIGINT UNSIGNED NULL,
    preferred_language  VARCHAR(8)      NOT NULL DEFAULT 'en',
    status              VARCHAR(32)     NOT NULL DEFAULT 'ACTIVE',
    last_login_at       DATETIME(6)     NULL,
    created_at          DATETIME(6)     NOT NULL,
    updated_at          DATETIME(6)     NOT NULL,
    deleted_at          DATETIME(6)     NULL,
    version             INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uk_users_public_id UNIQUE (public_id),
    CONSTRAINT uk_users_phone UNIQUE (phone),
    CONSTRAINT uk_users_email UNIQUE (email),
    CONSTRAINT ck_users_status CHECK (status IN ('ACTIVE', 'BLOCKED', 'DELETED')),
    CONSTRAINT ck_users_language CHECK (preferred_language IN ('en', 'hi'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_users_preferred_city ON users (preferred_city_id);

CREATE TABLE user_roles (
    user_id  BIGINT UNSIGNED NOT NULL,
    role     VARCHAR(32)     NOT NULL,
    PRIMARY KEY (user_id, role),
    CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT ck_user_roles_role CHECK (role IN ('USER', 'BROKER', 'MODERATOR', 'ADMIN'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE broker_profiles (
    user_id              BIGINT UNSIGNED NOT NULL,
    agency_name          VARCHAR(150)    NULL,
    rera_number          VARCHAR(50)     NULL,
    rera_state           VARCHAR(8)      NOT NULL DEFAULT 'UP',
    office_address       VARCHAR(300)    NULL,
    operating_city_ids   JSON            NOT NULL,
    years_experience     INT             NULL,
    verification_status  VARCHAR(32)     NOT NULL DEFAULT 'UNVERIFIED',
    verified_at          DATETIME(6)     NULL,
    bio                  VARCHAR(1000)   NULL,
    created_at           DATETIME(6)     NOT NULL,
    updated_at           DATETIME(6)     NOT NULL,
    PRIMARY KEY (user_id),
    CONSTRAINT fk_broker_profiles_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ck_broker_profiles_status
        CHECK (verification_status IN ('UNVERIFIED', 'PENDING', 'VERIFIED', 'REJECTED')),
    CONSTRAINT ck_broker_profiles_experience CHECK (years_experience IS NULL OR years_experience >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE otp_challenges (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    public_id    CHAR(26)        NOT NULL,
    phone        VARCHAR(16)     NOT NULL,
    purpose      VARCHAR(32)     NOT NULL,
    code_hash    CHAR(64)        NOT NULL,
    attempts     INT             NOT NULL DEFAULT 0,
    expires_at   DATETIME(6)     NOT NULL,
    consumed_at  DATETIME(6)     NULL,
    request_ip   VARCHAR(45)     NULL,
    created_at   DATETIME(6)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_otp_challenges_public_id UNIQUE (public_id),
    CONSTRAINT ck_otp_challenges_purpose CHECK (purpose IN ('LOGIN', 'VERIFY_PHONE', 'ENQUIRY'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_otp_challenges_phone_created ON otp_challenges (phone, created_at);
CREATE INDEX ix_otp_challenges_created ON otp_challenges (created_at);

CREATE TABLE refresh_tokens (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id         BIGINT UNSIGNED NOT NULL,
    token_hash      CHAR(64)        NOT NULL,
    family_id       CHAR(26)        NOT NULL,
    client          VARCHAR(32)     NOT NULL,
    expires_at      DATETIME(6)     NOT NULL,
    revoked_at      DATETIME(6)     NULL,
    replaced_by_id  BIGINT UNSIGNED NULL,
    created_at      DATETIME(6)     NOT NULL,
    user_agent      VARCHAR(255)    NULL,
    ip              VARCHAR(45)     NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_refresh_tokens_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_refresh_tokens_replaced_by FOREIGN KEY (replaced_by_id) REFERENCES refresh_tokens (id),
    CONSTRAINT ck_refresh_tokens_client CHECK (client IN ('WEB', 'ANDROID', 'IOS'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_refresh_tokens_family ON refresh_tokens (family_id);
CREATE INDEX ix_refresh_tokens_user ON refresh_tokens (user_id);
