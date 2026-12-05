-- A captured charge can fund at most one advancement of the paid-through date.
ALTER TABLE billing_charge ADD COLUMN period_applied boolean NOT NULL DEFAULT false;
UPDATE billing_charge c SET period_applied=true
FROM billing_purchase p
WHERE p.id=c.purchase_id AND c.provider='RAZORPAY' AND p.verified_paid_count>0
  AND c.status='captured';
