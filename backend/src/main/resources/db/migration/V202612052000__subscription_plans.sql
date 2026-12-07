-- subscription module: plan catalogue (REQ-005). Prices and limits are data an ADMIN edits, never code.
-- Subscriptions and payments tables come with the payment slice (gateway decision ADR-011 pending).
-- NULL limit = unlimited. Prices in paise, excluding GST. Enum CHECKs compare case-sensitively.

CREATE TABLE plans (
    id                       BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    code                     VARCHAR(40)     NOT NULL,
    audience                 VARCHAR(16)     NOT NULL,
    -- PLAN: what a user is on (one at a time); ADD_ON: bought on top (extra listing, featured boost)
    kind                     VARCHAR(16)     NOT NULL,
    name                     VARCHAR(60)     NOT NULL,
    price_paise              BIGINT UNSIGNED NOT NULL,
    -- PLAN: length of one billing month; ADD_ON: how long the add-on lasts
    duration_days            INT UNSIGNED    NOT NULL,
    quarterly_discount_pct   TINYINT UNSIGNED NOT NULL DEFAULT 0,
    yearly_discount_pct      TINYINT UNSIGNED NOT NULL DEFAULT 0,
    max_active_listings      INT UNSIGNED    NULL,
    max_operating_cities     INT UNSIGNED    NULL,
    max_open_leads           INT UNSIGNED    NULL,
    crm_enabled              BOOLEAN         NOT NULL DEFAULT FALSE,
    sms_reminders            BOOLEAN         NOT NULL DEFAULT FALSE,
    daily_summary_sms        BOOLEAN         NOT NULL DEFAULT FALSE,
    featured_per_month       INT UNSIGNED    NOT NULL DEFAULT 0,
    priority_review          BOOLEAN         NOT NULL DEFAULT FALSE,
    is_active                BOOLEAN         NOT NULL DEFAULT TRUE,
    sort_order               INT             NOT NULL DEFAULT 0,
    created_at               DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at               DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    version                  INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uk_plans_code UNIQUE (code),
    CONSTRAINT ck_plans_audience CHECK (audience COLLATE utf8mb4_bin IN ('OWNER', 'BROKER')),
    CONSTRAINT ck_plans_kind CHECK (kind COLLATE utf8mb4_bin IN ('PLAN', 'ADD_ON')),
    CONSTRAINT ck_plans_discounts CHECK (quarterly_discount_pct <= 90 AND yearly_discount_pct <= 90),
    CONSTRAINT ck_plans_duration CHECK (duration_days > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Starting values (REQ-005, 2026-12-05). Admins change them later; this migration never runs again.
INSERT INTO plans (code, audience, kind, name, price_paise, duration_days, quarterly_discount_pct,
                   yearly_discount_pct, max_active_listings, max_operating_cities, max_open_leads,
                   crm_enabled, sms_reminders, daily_summary_sms, featured_per_month, priority_review,
                   sort_order)
VALUES
    ('OWNER_FREE',        'OWNER',  'PLAN',   'Free',          0,      90, 0,  0,  1,    NULL, NULL, FALSE, FALSE, FALSE, 0, FALSE, 10),
    ('OWNER_EXTRA_LISTING','OWNER', 'ADD_ON', 'Extra listing', 29900,  90, 0,  0,  1,    NULL, NULL, FALSE, FALSE, FALSE, 0, FALSE, 20),
    ('OWNER_FEATURED',    'OWNER',  'ADD_ON', 'Featured boost',19900,  15, 0,  0,  NULL, NULL, NULL, FALSE, FALSE, FALSE, 0, FALSE, 30),
    ('BROKER_STARTER',    'BROKER', 'PLAN',   'Starter',       0,      30, 0,  0,  5,    1,    50,   TRUE,  FALSE, FALSE, 0, FALSE, 40),
    ('BROKER_PRO',        'BROKER', 'PLAN',   'Pro',           99900,  30, 10, 20, 25,   3,    NULL, TRUE,  TRUE,  TRUE,  2, FALSE, 50),
    ('BROKER_BUSINESS',   'BROKER', 'PLAN',   'Business',      249900, 30, 10, 20, 75,   NULL, NULL, TRUE,  TRUE,  TRUE,  6, TRUE,  60);
