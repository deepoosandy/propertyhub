-- notification: find the upcoming items of a link target (NotificationApi.cancelUpcoming, T-012).
CREATE INDEX ix_notifications_target ON notifications (target_type, target_public_id);
