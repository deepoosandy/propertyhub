-- crm: broker pipeline (T-012, REQ-003 rules 1-8, REQ-004 rule 3). docs/database-design.md "crm".

-- leads: lost reason code (configured list) + optional note; free-text notes (r8).
ALTER TABLE leads
    ADD COLUMN lost_note VARCHAR(500)  NULL AFTER lost_reason,
    ADD COLUMN notes     VARCHAR(2000) NULL AFTER lost_note;
-- lead list without a stage filter, sorted by next follow-up; follow-up due filters and dashboard counts
CREATE INDEX ix_leads_owner_follow_up ON leads (owner_user_id, next_follow_up_at);

-- lead_activities: public id (API), FOLLOW_UP entries.
ALTER TABLE lead_activities ADD COLUMN public_id CHAR(26) NULL AFTER id;
-- existing rows: a deterministic id in the ULID alphabet (hex digits are valid Crockford base32)
UPDATE lead_activities SET public_id = CONCAT('0000000000', LPAD(HEX(id), 16, '0')) WHERE public_id IS NULL;
ALTER TABLE lead_activities
    MODIFY public_id CHAR(26) NOT NULL,
    ADD CONSTRAINT uk_lead_activities_public_id UNIQUE (public_id),
    DROP CHECK ck_lead_activities_type,
    ADD CONSTRAINT ck_lead_activities_type CHECK (type COLLATE utf8mb4_bin IN
        ('NOTE', 'CALL', 'WHATSAPP', 'SMS', 'EMAIL', 'STAGE_CHANGE', 'VISIT', 'FOLLOW_UP'));

-- follow_ups: owner (denormalised from the lead, for the daily summary and owner-wide queries), outcome.
ALTER TABLE follow_ups
    ADD COLUMN owner_user_id BIGINT UNSIGNED NULL AFTER lead_id,
    ADD COLUMN outcome_note  VARCHAR(1000)   NULL AFTER note;
UPDATE follow_ups f JOIN leads l ON l.id = f.lead_id SET f.owner_user_id = l.owner_user_id;
ALTER TABLE follow_ups MODIFY owner_user_id BIGINT UNSIGNED NOT NULL;
-- daily summary: an owner's PENDING follow-ups due in a day
CREATE INDEX ix_follow_ups_owner_status_due ON follow_ups (owner_user_id, status, due_at);

-- site_visits: owner (calendar, dashboard, daily summary), scheduling note, rating 1-5.
ALTER TABLE site_visits
    ADD COLUMN owner_user_id BIGINT UNSIGNED NULL AFTER lead_id,
    ADD COLUMN note          VARCHAR(500)    NULL AFTER status;
UPDATE site_visits v JOIN leads l ON l.id = v.lead_id SET v.owner_user_id = l.owner_user_id;
ALTER TABLE site_visits
    MODIFY owner_user_id BIGINT UNSIGNED NOT NULL,
    ADD CONSTRAINT ck_site_visits_rating CHECK (feedback_rating IS NULL OR feedback_rating BETWEEN 1 AND 5);
-- GET /crm/site-visits?from&to, dashboard visit counts, daily summary
CREATE INDEX ix_site_visits_owner_scheduled ON site_visits (owner_user_id, scheduled_at);

-- REQ-004 r3: one 08:00 summary per owner per local day, whatever the number of app instances.
CREATE TABLE crm_daily_summaries (
    owner_user_id BIGINT UNSIGNED NOT NULL,
    summary_date  DATE            NOT NULL,
    created_at    DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (owner_user_id, summary_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
