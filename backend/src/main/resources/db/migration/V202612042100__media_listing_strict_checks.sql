-- Enum CHECK constraints compare case-sensitively (the table collation is case-insensitive, so
-- 'draft' used to pass), and duplicate uploads per owner are prevented by the database.

-- media_assets ---------------------------------------------------------------------------------
ALTER TABLE media_assets DROP CHECK ck_media_assets_kind;
ALTER TABLE media_assets DROP CHECK ck_media_assets_status;
ALTER TABLE media_assets
    ADD CONSTRAINT ck_media_assets_kind CHECK (kind COLLATE utf8mb4_bin IN ('IMAGE', 'DOCUMENT')),
    ADD CONSTRAINT ck_media_assets_status CHECK (status COLLATE utf8mb4_bin IN
        ('UPLOADED', 'PROCESSED', 'FAILED', 'ORPHANED'));

-- duplicate-upload detection per owner, now enforced (MediaService returns the existing asset
-- when a concurrent upload of the same bytes loses the race)
ALTER TABLE media_assets ADD CONSTRAINT uk_media_assets_owner_checksum UNIQUE (owner_user_id, checksum_sha256);
DROP INDEX ix_media_assets_checksum ON media_assets;

-- properties -----------------------------------------------------------------------------------
ALTER TABLE properties DROP CHECK ck_properties_poster_type;
ALTER TABLE properties DROP CHECK ck_properties_transaction_type;
ALTER TABLE properties DROP CHECK ck_properties_property_type;
ALTER TABLE properties DROP CHECK ck_properties_status;
ALTER TABLE properties DROP CHECK ck_properties_area_unit;
ALTER TABLE properties DROP CHECK ck_properties_furnishing;
ALTER TABLE properties DROP CHECK ck_properties_facing;
ALTER TABLE properties DROP CHECK ck_properties_possession;
ALTER TABLE properties DROP CHECK ck_properties_ownership;
ALTER TABLE properties
    ADD CONSTRAINT ck_properties_poster_type CHECK (poster_type COLLATE utf8mb4_bin IN ('OWNER', 'BROKER')),
    ADD CONSTRAINT ck_properties_transaction_type CHECK (transaction_type COLLATE utf8mb4_bin IN ('SALE', 'RENT')),
    ADD CONSTRAINT ck_properties_property_type CHECK (property_type COLLATE utf8mb4_bin IN
        ('APARTMENT', 'INDEPENDENT_HOUSE', 'VILLA', 'BUILDER_FLOOR', 'PLOT', 'SHOP', 'OFFICE', 'WAREHOUSE', 'SHOWROOM', 'AGRICULTURAL_LAND')),
    ADD CONSTRAINT ck_properties_status CHECK (status COLLATE utf8mb4_bin IN
        ('DRAFT', 'PENDING_REVIEW', 'ACTIVE', 'PAUSED', 'REJECTED', 'SUSPENDED', 'SOLD', 'RENTED', 'EXPIRED')),
    ADD CONSTRAINT ck_properties_area_unit CHECK (area_unit COLLATE utf8mb4_bin IN ('SQFT', 'SQYD', 'SQM', 'ACRE', 'BIGHA', 'BISWA')),
    ADD CONSTRAINT ck_properties_furnishing CHECK (furnishing IS NULL OR furnishing COLLATE utf8mb4_bin IN
        ('UNFURNISHED', 'SEMI_FURNISHED', 'FURNISHED')),
    ADD CONSTRAINT ck_properties_facing CHECK (facing IS NULL OR facing COLLATE utf8mb4_bin IN
        ('N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW')),
    ADD CONSTRAINT ck_properties_possession CHECK (possession_status IS NULL OR possession_status COLLATE utf8mb4_bin IN
        ('READY', 'UNDER_CONSTRUCTION')),
    ADD CONSTRAINT ck_properties_ownership CHECK (ownership_type IS NULL OR ownership_type COLLATE utf8mb4_bin IN
        ('FREEHOLD', 'LEASEHOLD', 'POWER_OF_ATTORNEY', 'CO_OPERATIVE'));
