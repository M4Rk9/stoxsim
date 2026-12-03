ALTER TABLE billing_event ADD COLUMN support_actor_id UUID REFERENCES app_user(id) ON DELETE SET NULL;
