-- notification: optional link target of in-app items, and inbox indexes for the
-- "visible once scheduled_at has passed, newest due first" rule (docs/database-design.md "notification", T-012a).

ALTER TABLE notifications
    ADD COLUMN target_type      VARCHAR(32) NULL AFTER read_at,
    ADD COLUMN target_public_id CHAR(26)    NULL AFTER target_type,
    ADD CONSTRAINT ck_notifications_target_type CHECK (target_type COLLATE utf8mb4_bin IN ('ENQUIRY', 'LEAD', 'FOLLOW_UP', 'SITE_VISIT')),
    ADD CONSTRAINT ck_notifications_target_pair CHECK ((target_type IS NULL) = (target_public_id IS NULL));

-- IN_APP rows are now always stored SENT (visibility is decided by scheduled_at alone).
UPDATE notifications
   SET status = 'SENT', sent_at = scheduled_at, updated_at = CURRENT_TIMESTAMP(6), version = version + 1
 WHERE channel = 'IN_APP' AND status = 'PENDING';

-- in-app list: user_id = ? AND channel = 'IN_APP' AND scheduled_at <= now ORDER BY scheduled_at DESC, id DESC
DROP INDEX ix_notifications_user_channel_created ON notifications;
CREATE INDEX ix_notifications_user_channel_scheduled ON notifications (user_id, channel, scheduled_at);
-- bell badge and read-all: ... AND read_at IS NULL AND scheduled_at <= now
DROP INDEX ix_notifications_user_channel_read ON notifications;
CREATE INDEX ix_notifications_user_channel_read_scheduled ON notifications (user_id, channel, read_at, scheduled_at);
