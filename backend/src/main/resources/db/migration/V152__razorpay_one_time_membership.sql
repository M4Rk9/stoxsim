ALTER TABLE user_subscription
    ADD COLUMN membership_access_until TIMESTAMPTZ;

CREATE TABLE razorpay_membership_order (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    request_key UUID NOT NULL,
    provider_order_id VARCHAR(64) NOT NULL UNIQUE,
    provider_payment_id VARCHAR(64) UNIQUE,
    amount_paise INTEGER NOT NULL CHECK (amount_paise = 4900),
    currency VARCHAR(3) NOT NULL CHECK (currency = 'INR'),
    status VARCHAR(16) NOT NULL CHECK (status IN ('CREATED', 'PAID')),
    access_until TIMESTAMPTZ,
    paid_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, request_key),
    CHECK (
        (status = 'CREATED' AND provider_payment_id IS NULL AND access_until IS NULL AND paid_at IS NULL)
        OR
        (status = 'PAID' AND provider_payment_id IS NOT NULL AND access_until IS NOT NULL AND paid_at IS NOT NULL)
    )
);

CREATE UNIQUE INDEX razorpay_membership_one_open_order
    ON razorpay_membership_order(user_id) WHERE status = 'CREATED';
