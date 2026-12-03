CREATE TABLE finwiz_answer_report (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    answer TEXT NOT NULL CHECK (char_length(answer) BETWEEN 1 AND 6000),
    reason VARCHAR(24) NOT NULL CHECK (reason IN ('HARMFUL', 'MISLEADING', 'OTHER')),
    created_at TIMESTAMPTZ NOT NULL,
    reviewed_at TIMESTAMPTZ
);
CREATE INDEX finwiz_report_queue ON finwiz_answer_report (created_at, id) WHERE reviewed_at IS NULL;
CREATE INDEX finwiz_report_retention ON finwiz_answer_report (created_at);
CREATE INDEX finwiz_report_owner ON finwiz_answer_report (user_id);
