-- Record provider-confirmed purchases even when their notifications cross.
-- New checkout creation remains serialized by the account row lock and eligibility check.
CREATE INDEX billing_user_access ON billing_purchase(user_id, access_until) WHERE access_until IS NOT NULL;
CREATE UNIQUE INDEX billing_one_unlinked_checkout ON billing_purchase(user_id)
    WHERE provider = 'RAZORPAY' AND status = 'CREATING' AND provider_reference IS NULL;
DROP INDEX billing_one_open_purchase;
