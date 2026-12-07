-- subscription: a payment Razorpay captured that could not be applied (REQ-005 r8, decision A, 2026-12-06):
-- the upgrade credit it relied on shrank or was used by another checkout, so nothing was activated and the
-- admin refunds it by hand in Razorpay. Like PAID it always has paid_at and gateway_payment_id.
ALTER TABLE payments DROP CHECK ck_payments_status;
ALTER TABLE payments DROP CHECK ck_payments_paid;
ALTER TABLE payments
    ADD CONSTRAINT ck_payments_status CHECK (status COLLATE utf8mb4_bin IN ('CREATED', 'PAID', 'FAILED', 'REFUND_DUE')),
    ADD CONSTRAINT ck_payments_paid CHECK (status COLLATE utf8mb4_bin NOT IN ('PAID', 'REFUND_DUE')
        OR (paid_at IS NOT NULL AND gateway_payment_id IS NOT NULL));
