-- subscription: one lock row per buyer (REQ-005 r8, T-027b review). Every checkout and every payment settlement of a
-- user first takes SELECT ... FOR UPDATE on this row, so they are serialised even when the user has no running or
-- pending purchase rows to lock. Created on the user's first checkout or settlement. user_id is identity's id
-- (no FK across modules); identity's users table is never locked from subscription.
CREATE TABLE subscription_accounts (
    user_id     BIGINT UNSIGNED NOT NULL,
    created_at  DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    -- query: per-user lock (SELECT user_id FROM subscription_accounts WHERE user_id = ? FOR UPDATE)
    PRIMARY KEY (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
