-- media module: uploaded files (docs/database-design.md "media").
-- owner_user_id references identity.users by id without an FK (cross-module rule).

CREATE TABLE media_assets (
    id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    public_id        CHAR(26)        NOT NULL,
    owner_user_id    BIGINT UNSIGNED NOT NULL,
    kind             VARCHAR(32)     NOT NULL,
    storage_key      VARCHAR(255)    NOT NULL,
    mime_type        VARCHAR(100)    NOT NULL,
    size_bytes       BIGINT UNSIGNED NOT NULL,
    width            INT UNSIGNED    NULL,
    height           INT UNSIGNED    NULL,
    variants         JSON            NULL,
    checksum_sha256  CHAR(64)        NOT NULL,
    status           VARCHAR(32)     NOT NULL DEFAULT 'UPLOADED',
    created_at       DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at       DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_media_assets_public_id UNIQUE (public_id),
    CONSTRAINT uk_media_assets_storage_key UNIQUE (storage_key),
    CONSTRAINT ck_media_assets_kind CHECK (kind IN ('IMAGE', 'DOCUMENT')),
    CONSTRAINT ck_media_assets_status CHECK (status IN ('UPLOADED', 'PROCESSED', 'FAILED', 'ORPHANED')),
    CONSTRAINT ck_media_assets_size CHECK (size_bytes > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- "my uploads" and ownership checks when attaching media to a listing
CREATE INDEX ix_media_assets_owner ON media_assets (owner_user_id, created_at);
-- orphan / failed-processing cleanup job
CREATE INDEX ix_media_assets_status ON media_assets (status, created_at);
-- duplicate-upload detection per owner
CREATE INDEX ix_media_assets_checksum ON media_assets (owner_user_id, checksum_sha256);
