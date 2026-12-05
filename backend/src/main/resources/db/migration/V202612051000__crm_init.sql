-- crm module: enquiries, leads, lead activities, follow-ups, site visits (docs/database-design.md "crm").
-- FKs only between crm tables. Users, properties and cities are other modules' rows: indexed ids, no FK.
-- Enum CHECKs compare case-sensitively (utf8mb4_bin), like V202612042100.

CREATE TABLE leads (
    id                     BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    public_id              CHAR(26)        NOT NULL,
    owner_user_id          BIGINT UNSIGNED NOT NULL,
    -- REQ-003 r8: first enquiry's listing city; manual leads pick one of the broker's cities
    city_id                BIGINT UNSIGNED NOT NULL,
    assigned_to_user_id    BIGINT UNSIGNED NULL,
    contact_name           VARCHAR(100)    NULL,
    contact_phone          VARCHAR(16)     NOT NULL,
    contact_email          VARCHAR(254)    NULL,
    source                 VARCHAR(32)     NOT NULL,
    stage                  VARCHAR(32)     NOT NULL DEFAULT 'NEW',
    lost_reason            VARCHAR(255)    NULL,
    requirement            JSON            NULL,
    interested_property_ids JSON           NULL,
    next_follow_up_at      DATETIME(6)     NULL,
    last_activity_at       DATETIME(6)     NULL,
    created_at             DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at             DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    deleted_at             DATETIME(6)     NULL,
    version                INT             NOT NULL DEFAULT 0,
    -- one live lead per contact phone per owner (soft-deleted rows give NULL, which UNIQUE allows repeatedly)
    active_phone           VARCHAR(16) AS (IF(deleted_at IS NULL, contact_phone, NULL)) STORED,
    PRIMARY KEY (id),
    CONSTRAINT uk_leads_public_id UNIQUE (public_id),
    -- enquiry upsert / manual lead: "the owner's live lead for this phone"
    CONSTRAINT uk_leads_owner_active_phone UNIQUE (owner_user_id, active_phone),
    CONSTRAINT ck_leads_source CHECK (source COLLATE utf8mb4_bin IN ('ENQUIRY', 'MANUAL', 'REFERRAL', 'WALK_IN')),
    CONSTRAINT ck_leads_stage CHECK (stage COLLATE utf8mb4_bin IN
        ('NEW', 'CONTACTED', 'SITE_VISIT_SCHEDULED', 'NEGOTIATION', 'WON', 'LOST'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- CRM lead list of an owner, filtered by stage, sorted by next follow-up
CREATE INDEX ix_leads_owner_stage_follow_up ON leads (owner_user_id, stage, next_follow_up_at);
-- CRM lead list of an owner filtered by city (and stage)
CREATE INDEX ix_leads_owner_city_stage ON leads (owner_user_id, city_id, stage);

CREATE TABLE enquiries (
    id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    public_id        CHAR(26)        NOT NULL,
    property_id      BIGINT UNSIGNED NOT NULL,
    -- city of the listing at enquiry time (city-aware enquiries and reports without cross-module joins)
    city_id          BIGINT UNSIGNED NOT NULL,
    poster_user_id   BIGINT UNSIGNED NOT NULL,
    buyer_user_id    BIGINT UNSIGNED NULL,
    buyer_name       VARCHAR(100)    NULL,
    buyer_phone      VARCHAR(16)     NOT NULL,
    buyer_email      VARCHAR(254)    NULL,
    message          VARCHAR(1000)   NULL,
    channel          VARCHAR(32)     NOT NULL DEFAULT 'FORM',
    source           VARCHAR(32)     NOT NULL DEFAULT 'WEB',
    lead_id          BIGINT UNSIGNED NOT NULL,
    created_at       DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_enquiries_public_id UNIQUE (public_id),
    CONSTRAINT fk_enquiries_lead FOREIGN KEY (lead_id) REFERENCES leads (id),
    CONSTRAINT ck_enquiries_channel CHECK (channel COLLATE utf8mb4_bin IN ('FORM', 'CALL_CLICK', 'WHATSAPP_CLICK')),
    CONSTRAINT ck_enquiries_source CHECK (source COLLATE utf8mb4_bin IN ('WEB', 'ANDROID', 'IOS'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- poster inbox: GET /me/enquiries/received, newest first
CREATE INDEX ix_enquiries_poster_created ON enquiries (poster_user_id, created_at);
-- buyer history: GET /me/enquiries/sent, newest first
CREATE INDEX ix_enquiries_buyer_created ON enquiries (buyer_user_id, created_at);
-- 24 h rule: latest enquiry of this buyer phone on this property
CREATE INDEX ix_enquiries_property_phone_created ON enquiries (property_id, buyer_phone, created_at);
-- city-wise enquiry reports
CREATE INDEX ix_enquiries_city_created ON enquiries (city_id, created_at);

CREATE TABLE lead_activities (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    lead_id        BIGINT UNSIGNED NOT NULL,
    -- NULL when the actor has no account (anonymous enquiry)
    actor_user_id  BIGINT UNSIGNED NULL,
    type           VARCHAR(32)     NOT NULL,
    body           TEXT            NULL,
    metadata       JSON            NULL,
    created_at     DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT fk_lead_activities_lead FOREIGN KEY (lead_id) REFERENCES leads (id),
    CONSTRAINT ck_lead_activities_type CHECK (type COLLATE utf8mb4_bin IN
        ('NOTE', 'CALL', 'WHATSAPP', 'SMS', 'EMAIL', 'STAGE_CHANGE', 'VISIT'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- timeline of one lead, newest first
CREATE INDEX ix_lead_activities_lead_created ON lead_activities (lead_id, created_at);

CREATE TABLE follow_ups (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    public_id         CHAR(26)        NOT NULL,
    lead_id           BIGINT UNSIGNED NOT NULL,
    due_at            DATETIME(6)     NOT NULL,
    note              VARCHAR(1000)   NULL,
    status            VARCHAR(32)     NOT NULL DEFAULT 'PENDING',
    completed_at      DATETIME(6)     NULL,
    reminder_sent_at  DATETIME(6)     NULL,
    created_at        DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at        DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    version           INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uk_follow_ups_public_id UNIQUE (public_id),
    CONSTRAINT fk_follow_ups_lead FOREIGN KEY (lead_id) REFERENCES leads (id),
    CONSTRAINT ck_follow_ups_status CHECK (status COLLATE utf8mb4_bin IN ('PENDING', 'DONE', 'MISSED', 'CANCELLED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- reminder job: PENDING follow-ups due before a time
CREATE INDEX ix_follow_ups_status_due ON follow_ups (status, due_at);
-- follow-ups of one lead (lead detail, next follow-up recalculation)
CREATE INDEX ix_follow_ups_lead_due ON follow_ups (lead_id, due_at);

CREATE TABLE site_visits (
    id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    public_id        CHAR(26)        NOT NULL,
    lead_id          BIGINT UNSIGNED NOT NULL,
    -- NULL for an off-platform property
    property_id      BIGINT UNSIGNED NULL,
    scheduled_at     DATETIME(6)     NOT NULL,
    status           VARCHAR(32)     NOT NULL DEFAULT 'SCHEDULED',
    outcome_note     VARCHAR(1000)   NULL,
    feedback_rating  TINYINT UNSIGNED NULL,
    created_at       DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at       DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    version          INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uk_site_visits_public_id UNIQUE (public_id),
    CONSTRAINT fk_site_visits_lead FOREIGN KEY (lead_id) REFERENCES leads (id),
    CONSTRAINT ck_site_visits_status CHECK (status COLLATE utf8mb4_bin IN ('SCHEDULED', 'COMPLETED', 'CANCELLED', 'NO_SHOW'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- visits of one lead in date order (lead detail, upcoming visits)
CREATE INDEX ix_site_visits_lead_scheduled ON site_visits (lead_id, scheduled_at);
