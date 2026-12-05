ALTER TABLE razorpay_test_subscription
    ADD COLUMN archived boolean NOT NULL DEFAULT false,
    ADD COLUMN checkout_url text;

DROP INDEX razorpay_test_one_open;
CREATE UNIQUE INDEX razorpay_test_one_open ON razorpay_test_subscription(user_id)
    WHERE NOT archived AND status NOT IN ('cancelled','completed','expired');
