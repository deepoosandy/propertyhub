-- moderation module: audit trail of moderator decisions (docs/database-design.md "moderation").
-- target_id / moderator_user_id reference other modules' rows by id without FKs (cross-module rule).
-- `reports` (abuse reports) is added later with the reporting feature.

CREATE TABLE moderation_actions (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    target_type        VARCHAR(32)     NOT NULL,
    target_id          BIGINT UNSIGNED NOT NULL,
    moderator_user_id  BIGINT UNSIGNED NOT NULL,
    action             VARCHAR(32)     NOT NULL,
    reason_code        VARCHAR(50)     NULL,
    note               VARCHAR(1000)   NULL,
    created_at         DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT ck_moderation_actions_target_type CHECK (target_type COLLATE utf8mb4_bin IN ('PROPERTY', 'USER', 'BROKER_PROFILE')),
    CONSTRAINT ck_moderation_actions_action CHECK (action COLLATE utf8mb4_bin IN ('APPROVE', 'REJECT', 'SUSPEND', 'REINSTATE', 'VERIFY'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- decision history of one listing / user / broker profile (latest rejection reason, audit view)
CREATE INDEX ix_moderation_actions_target ON moderation_actions (target_type, target_id, created_at);
-- "what did this moderator do" audit queries
CREATE INDEX ix_moderation_actions_moderator ON moderation_actions (moderator_user_id, created_at);
