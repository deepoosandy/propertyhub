-- subscription module: plan purchases, Razorpay payments, webhook idempotency, broker featured allowance
-- (REQ-005 r1, r4, r5, r7, r8; ADR-011). No GST yet: the amount charged is the price minus any upgrade credit.
-- user_id / property_id belong to other modules: indexed, no FK. Enum CHECKs compare case-sensitively.
-- No card or UPI data is ever stored.

-- One row per purchase of a PLAN or ADD_ON (plans.kind). A purchase is switched on only once Razorpay
-- confirms the payment (PENDING_PAYMENT -> ACTIVE, or SCHEDULED when a lower plan starts after the
-- current paid one ends). starts_at/ends_at are set at activation, so they are NULL while pending.
CREATE TABLE subscriptions (
    id                BIGINT UNSIGNED  NOT NULL AUTO_INCREMENT,
    public_id         CHAR(26)         NOT NULL,
    user_id           BIGINT UNSIGNED  NOT NULL,
    plan_id           BIGINT UNSIGNED  NOT NULL,
    -- price, discounts and limits frozen at purchase; later admin edits to plans do not change it
    plan_snapshot     JSON             NOT NULL,
    -- PLAN: 1, 3 or 12 prepaid months; ADD_ON: NULL
    billing_months    TINYINT UNSIGNED NULL,
    status            VARCHAR(32)      NOT NULL,
    starts_at         DATETIME(6)      NULL,
    ends_at           DATETIME(6)      NULL,
    -- featured boost target (listing module id); NULL for every other purchase
    property_id       BIGINT UNSIGNED  NULL,
    -- 3-day renewal reminder claim (set once, so the reminder is sent once whatever the instance count)
    reminder_sent_at  DATETIME(6)      NULL,
    created_at        DATETIME(6)      NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at        DATETIME(6)      NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    version           INT              NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uk_subscriptions_public_id UNIQUE (public_id),
    CONSTRAINT fk_subscriptions_plan FOREIGN KEY (plan_id) REFERENCES plans (id),
    CONSTRAINT ck_subscriptions_status CHECK (status COLLATE utf8mb4_bin IN
        ('PENDING_PAYMENT', 'ACTIVE', 'SCHEDULED', 'EXPIRED', 'CANCELLED')),
    CONSTRAINT ck_subscriptions_billing_months CHECK (billing_months IS NULL OR billing_months IN (1, 3, 12)),
    -- ACTIVE, SCHEDULED and EXPIRED rows always have a period
    CONSTRAINT ck_subscriptions_period CHECK (
        (status COLLATE utf8mb4_bin IN ('PENDING_PAYMENT', 'CANCELLED'))
        OR (starts_at IS NOT NULL AND ends_at IS NOT NULL)),
    CONSTRAINT ck_subscriptions_period_order CHECK (starts_at IS NULL OR ends_at IS NULL OR ends_at > starts_at),
    -- query: a user's current / scheduled plan and purchase history (WHERE user_id = ? AND status IN (...) ORDER BY ends_at)
    INDEX ix_subscriptions_user_status_ends (user_id, status, ends_at),
    -- query: active add-ons of one plan per user, e.g. extra-listing slots (WHERE user_id = ? AND plan_id = ? AND status = 'ACTIVE' AND ends_at > now)
    INDEX ix_subscriptions_user_plan_status_ends (user_id, plan_id, status, ends_at),
    -- query: expiry job and 3-day renewal reminder job (WHERE status = ? AND ends_at < ?), also SCHEDULED -> ACTIVE start
    INDEX ix_subscriptions_status_ends (status, ends_at),
    -- query: boosts of a listing (WHERE property_id = ? AND status = 'ACTIVE')
    INDEX ix_subscriptions_property (property_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- One row per checkout (one Razorpay order). A purchase that costs nothing after credit needs no payment row.
CREATE TABLE payments (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    public_id           CHAR(26)        NOT NULL,
    subscription_id     BIGINT UNSIGNED NOT NULL,
    user_id             BIGINT UNSIGNED NOT NULL,
    -- amount charged in paise = price - credit_paise (no GST yet)
    amount_paise        BIGINT UNSIGNED NOT NULL,
    -- unused days of the current paid plan credited pro rata on an upgrade
    credit_paise        BIGINT UNSIGNED NOT NULL DEFAULT 0,
    currency            CHAR(3)         NOT NULL DEFAULT 'INR',
    gateway             VARCHAR(16)     NOT NULL DEFAULT 'RAZORPAY',
    gateway_order_id    VARCHAR(64)     NOT NULL,
    gateway_payment_id  VARCHAR(64)     NULL,
    status              VARCHAR(16)     NOT NULL,
    failure_reason      VARCHAR(255)    NULL,
    paid_at             DATETIME(6)     NULL,
    created_at          DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at          DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    version             INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uk_payments_public_id UNIQUE (public_id),
    -- query: webhook / checkout callback lookup by Razorpay order id
    CONSTRAINT uk_payments_gateway_order UNIQUE (gateway_order_id),
    -- query: lookup by Razorpay payment id; NULLs allowed many times
    CONSTRAINT uk_payments_gateway_payment UNIQUE (gateway_payment_id),
    CONSTRAINT fk_payments_subscription FOREIGN KEY (subscription_id) REFERENCES subscriptions (id),
    CONSTRAINT ck_payments_status CHECK (status COLLATE utf8mb4_bin IN ('CREATED', 'PAID', 'FAILED')),
    CONSTRAINT ck_payments_currency CHECK (currency COLLATE utf8mb4_bin = 'INR'),
    CONSTRAINT ck_payments_gateway CHECK (gateway COLLATE utf8mb4_bin = 'RAZORPAY'),
    CONSTRAINT ck_payments_amount CHECK (amount_paise > 0),
    CONSTRAINT ck_payments_paid CHECK (status COLLATE utf8mb4_bin <> 'PAID'
        OR (paid_at IS NOT NULL AND gateway_payment_id IS NOT NULL)),
    -- query: a user's payment history / receipts (WHERE user_id = ? ORDER BY created_at DESC)
    INDEX ix_payments_user_created (user_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Webhook idempotency: the handler inserts the event first; a duplicate key means it was already processed.
-- Razorpay payloads carry no card numbers; kept for audit.
CREATE TABLE payment_webhook_events (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    gateway      VARCHAR(16)     NOT NULL DEFAULT 'RAZORPAY',
    event_id     VARCHAR(64)     NOT NULL,
    event_type   VARCHAR(64)     NOT NULL,
    payload      JSON            NOT NULL,
    received_at  DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    -- query: idempotency claim (INSERT ... duplicate key on (gateway, event_id))
    CONSTRAINT uk_payment_webhook_events_event UNIQUE (gateway, event_id),
    CONSTRAINT ck_payment_webhook_events_gateway CHECK (gateway COLLATE utf8mb4_bin = 'RAZORPAY')
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Broker monthly featured allowance (plans.featured_per_month): one row per listing a broker features in a
-- calendar month (IST). month = first day of that month. Featured state itself is properties.featured_until.
CREATE TABLE featured_uses (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id      BIGINT UNSIGNED NOT NULL,
    property_id  BIGINT UNSIGNED NOT NULL,
    month        DATE            NOT NULL,
    created_at   DATETIME(6)     NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    -- query: uses this month (SELECT COUNT(*) WHERE user_id = ? AND month = ?); also stops counting a listing twice
    CONSTRAINT uk_featured_uses_user_month_property UNIQUE (user_id, month, property_id),
    CONSTRAINT ck_featured_uses_month CHECK (DAYOFMONTH(month) = 1)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
