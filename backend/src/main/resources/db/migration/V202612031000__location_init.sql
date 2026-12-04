-- location module: states, cities, localities (docs/database-design.md "location").

CREATE TABLE states (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    code        VARCHAR(8)      NOT NULL,
    name        VARCHAR(100)    NOT NULL,
    created_at  DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at  DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_states_code UNIQUE (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE cities (
    id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    public_id            CHAR(26)        NOT NULL,
    state_id             BIGINT UNSIGNED NOT NULL,
    name                 VARCHAR(100)    NOT NULL,
    slug                 VARCHAR(100)    NOT NULL,
    is_active            BOOLEAN         NOT NULL DEFAULT TRUE,
    bigha_in_sqft        DECIMAL(12, 2)  NULL,
    biswa_in_sqft        DECIMAL(12, 2)  NULL,
    listing_expiry_days  INT             NULL,
    latitude             DECIMAL(9, 6)   NULL,
    longitude            DECIMAL(9, 6)   NULL,
    sort_order           INT             NOT NULL DEFAULT 0,
    created_at           DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at           DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_cities_public_id UNIQUE (public_id),
    CONSTRAINT uk_cities_slug UNIQUE (slug),
    CONSTRAINT fk_cities_state FOREIGN KEY (state_id) REFERENCES states (id),
    CONSTRAINT ck_cities_listing_expiry CHECK (listing_expiry_days IS NULL OR listing_expiry_days > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE INDEX ix_cities_active_sort ON cities (is_active, sort_order, name);

CREATE TABLE localities (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    public_id   CHAR(26)        NOT NULL,
    city_id     BIGINT UNSIGNED NOT NULL,
    name        VARCHAR(150)    NOT NULL,
    slug        VARCHAR(150)    NOT NULL,
    pincode     CHAR(6)         NULL,
    latitude    DECIMAL(9, 6)   NULL,
    longitude   DECIMAL(9, 6)   NULL,
    is_active   BOOLEAN         NOT NULL DEFAULT TRUE,
    aliases     JSON            NULL,
    created_at  DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at  DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_localities_public_id UNIQUE (public_id),
    CONSTRAINT uk_localities_city_slug UNIQUE (city_id, slug),
    CONSTRAINT fk_localities_city FOREIGN KEY (city_id) REFERENCES cities (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Prefix autocomplete: WHERE city_id = ? AND is_active AND name LIKE 'q%'
CREATE INDEX ix_localities_city_name ON localities (city_id, is_active, name);
