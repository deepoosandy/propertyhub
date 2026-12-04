-- listing module: properties, media links, amenities, shortlists (docs/database-design.md "listing").
-- Cross-module references (users, cities, localities, media_assets) are indexed IDs without FKs.

CREATE TABLE properties (
    id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    public_id            CHAR(26)        NOT NULL,
    slug                 VARCHAR(200)    NOT NULL,
    posted_by_user_id    BIGINT UNSIGNED NOT NULL,
    poster_type          VARCHAR(32)     NOT NULL,
    transaction_type     VARCHAR(32)     NOT NULL,
    property_type        VARCHAR(32)     NOT NULL,
    status               VARCHAR(32)     NOT NULL DEFAULT 'DRAFT',
    title                VARCHAR(150)    NOT NULL,
    description          TEXT            NULL,
    city_id              BIGINT UNSIGNED NOT NULL,
    locality_id          BIGINT UNSIGNED NULL,
    address_line         VARCHAR(255)    NULL,
    landmark             VARCHAR(150)    NULL,
    pincode              CHAR(6)         NULL,
    latitude             DECIMAL(9, 6)   NULL,
    longitude            DECIMAL(9, 6)   NULL,
    show_exact_location  BOOLEAN         NOT NULL DEFAULT FALSE,
    price                BIGINT UNSIGNED NOT NULL,
    price_negotiable     BOOLEAN         NOT NULL DEFAULT FALSE,
    maintenance_monthly  BIGINT UNSIGNED NULL,
    security_deposit     BIGINT UNSIGNED NULL,
    area_value           DECIMAL(12, 2)  NOT NULL,
    area_unit            VARCHAR(32)     NOT NULL,
    -- normalised by the application (bigha/biswa factors are per city, so not a generated column)
    area_sqft            DECIMAL(14, 2)  NOT NULL,
    carpet_area_sqft     DECIMAL(12, 2)  NULL,
    plot_length_ft       DECIMAL(8, 2)   NULL,
    plot_width_ft        DECIMAL(8, 2)   NULL,
    bedrooms             TINYINT UNSIGNED NULL,
    bathrooms            TINYINT UNSIGNED NULL,
    balconies            TINYINT UNSIGNED NULL,
    floor_number         SMALLINT        NULL,
    total_floors         SMALLINT UNSIGNED NULL,
    furnishing           VARCHAR(32)     NULL,
    facing               VARCHAR(2)      NULL,
    age_years            TINYINT UNSIGNED NULL,
    possession_status    VARCHAR(32)     NULL,
    available_from       DATE            NULL,
    ownership_type       VARCHAR(32)     NULL,
    rera_project_id      VARCHAR(64)     NULL,
    attributes           JSON            NULL,
    is_featured          BOOLEAN         NOT NULL DEFAULT FALSE,
    featured_until       DATETIME(6)     NULL,
    published_at         DATETIME(6)     NULL,
    expires_at           DATETIME(6)     NULL,
    view_count           INT UNSIGNED    NOT NULL DEFAULT 0,
    enquiry_count        INT UNSIGNED    NOT NULL DEFAULT 0,
    created_at           DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at           DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    deleted_at           DATETIME(6)     NULL,
    version              INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uk_properties_public_id UNIQUE (public_id),
    CONSTRAINT ck_properties_poster_type CHECK (poster_type IN ('OWNER', 'BROKER')),
    CONSTRAINT ck_properties_transaction_type CHECK (transaction_type IN ('SALE', 'RENT')),
    CONSTRAINT ck_properties_property_type CHECK (property_type IN
        ('APARTMENT', 'INDEPENDENT_HOUSE', 'VILLA', 'BUILDER_FLOOR', 'PLOT', 'SHOP', 'OFFICE', 'WAREHOUSE', 'SHOWROOM', 'AGRICULTURAL_LAND')),
    CONSTRAINT ck_properties_status CHECK (status IN
        ('DRAFT', 'PENDING_REVIEW', 'ACTIVE', 'PAUSED', 'REJECTED', 'SUSPENDED', 'SOLD', 'RENTED', 'EXPIRED')),
    CONSTRAINT ck_properties_area_unit CHECK (area_unit IN ('SQFT', 'SQYD', 'SQM', 'ACRE', 'BIGHA', 'BISWA')),
    CONSTRAINT ck_properties_furnishing CHECK (furnishing IS NULL OR furnishing IN ('UNFURNISHED', 'SEMI_FURNISHED', 'FURNISHED')),
    CONSTRAINT ck_properties_facing CHECK (facing IS NULL OR facing IN ('N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW')),
    CONSTRAINT ck_properties_possession CHECK (possession_status IS NULL OR possession_status IN ('READY', 'UNDER_CONSTRUCTION')),
    CONSTRAINT ck_properties_ownership CHECK (ownership_type IS NULL OR ownership_type IN
        ('FREEHOLD', 'LEASEHOLD', 'POWER_OF_ATTORNEY', 'CO_OPERATIVE')),
    CONSTRAINT ck_properties_price CHECK (price >= 1),
    CONSTRAINT ck_properties_area CHECK (area_value > 0 AND area_sqft > 0),
    CONSTRAINT ck_properties_rooms CHECK ((bedrooms IS NULL OR bedrooms <= 20) AND (bathrooms IS NULL OR bathrooms <= 20)),
    CONSTRAINT ck_properties_pincode CHECK (pincode IS NULL OR pincode REGEXP '^[1-9][0-9]{5}$')
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- city search: filters on status/transaction/type, sorted or ranged by price
CREATE INDEX idx_search_main ON properties (city_id, status, transaction_type, property_type, price);
-- locality search
CREATE INDEX idx_search_locality ON properties (locality_id, status, transaction_type, price);
-- "my listings" for owners and brokers
CREATE INDEX idx_poster ON properties (posted_by_user_id, status);
-- expiry job: ACTIVE listings past expires_at
CREATE INDEX idx_expiry ON properties (status, expires_at);
-- free-text search box
CREATE FULLTEXT INDEX ft_title_desc ON properties (title, description);

CREATE TABLE property_media (
    property_id     BIGINT UNSIGNED NOT NULL,
    media_asset_id  BIGINT UNSIGNED NOT NULL,
    sort_order      SMALLINT UNSIGNED NOT NULL DEFAULT 0,
    is_cover        BOOLEAN         NOT NULL DEFAULT FALSE,
    caption         VARCHAR(120)    NULL,
    PRIMARY KEY (property_id, media_asset_id),
    CONSTRAINT fk_property_media_property FOREIGN KEY (property_id) REFERENCES properties (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- find listings using a media asset (orphan cleanup, deletes)
CREATE INDEX ix_property_media_asset ON property_media (media_asset_id);

CREATE TABLE amenities (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    code              VARCHAR(50)     NOT NULL,
    label             VARCHAR(100)    NOT NULL,
    category          VARCHAR(50)     NULL,
    applicable_types  JSON            NULL,
    created_at        DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at        DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_amenities_code UNIQUE (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
-- Seeded by R__listing_amenity_seed.sql (provisional starter list).

CREATE TABLE property_amenities (
    property_id  BIGINT UNSIGNED NOT NULL,
    amenity_id   BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (property_id, amenity_id),
    CONSTRAINT fk_property_amenities_property FOREIGN KEY (property_id) REFERENCES properties (id) ON DELETE CASCADE,
    CONSTRAINT fk_property_amenities_amenity FOREIGN KEY (amenity_id) REFERENCES amenities (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE shortlists (
    user_id      BIGINT UNSIGNED NOT NULL,
    property_id  BIGINT UNSIGNED NOT NULL,
    created_at   DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id, property_id),
    CONSTRAINT fk_shortlists_property FOREIGN KEY (property_id) REFERENCES properties (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- "my shortlist" newest first
CREATE INDEX ix_shortlists_user_created ON shortlists (user_id, created_at);
-- shortlist counts per property
CREATE INDEX ix_shortlists_property ON shortlists (property_id);
