-- notification module: outbox of SMS / in-app notifications (docs/database-design.md "notification", REQ-004).
-- Rows are written in the caller's transaction and delivered later by NotificationDispatcher.
-- user_id references identity's users by id without an FK (cross-module rule).
-- device_tokens (push) comes later.

CREATE TABLE notifications (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    public_id      CHAR(26)        NOT NULL,
    user_id        BIGINT UNSIGNED NULL,
    channel        VARCHAR(32)     NOT NULL,
    template_code  VARCHAR(64)     NOT NULL,
    recipient      VARCHAR(255)    NULL,
    payload        JSON            NULL,
    status         VARCHAR(32)     NOT NULL,
    attempts       INT             NOT NULL DEFAULT 0,
    last_error     VARCHAR(500)    NULL,
    scheduled_at   DATETIME(6)     NOT NULL,
    sent_at        DATETIME(6)     NULL,
    read_at        DATETIME(6)     NULL,
    created_at     DATETIME(6)     NOT NULL,
    updated_at     DATETIME(6)     NOT NULL,
    version        INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uq_notifications_public_id UNIQUE (public_id),
    CONSTRAINT ck_notifications_channel CHECK (channel COLLATE utf8mb4_bin IN ('SMS', 'EMAIL', 'PUSH', 'WHATSAPP', 'IN_APP')),
    CONSTRAINT ck_notifications_status CHECK (status COLLATE utf8mb4_bin IN ('PENDING', 'SENT', 'FAILED')),
    CONSTRAINT ck_notifications_attempts CHECK (attempts >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- dispatcher: due PENDING rows (status = 'PENDING' AND scheduled_at <= now ORDER BY scheduled_at ... FOR UPDATE SKIP LOCKED)
CREATE INDEX ix_notifications_status_scheduled ON notifications (status, scheduled_at);
-- in-app list: user's IN_APP items newest first
CREATE INDEX ix_notifications_user_channel_created ON notifications (user_id, channel, created_at);
-- bell badge: unread count and read-all (user_id = ? AND channel = 'IN_APP' AND read_at IS NULL)
CREATE INDEX ix_notifications_user_channel_read ON notifications (user_id, channel, read_at);
