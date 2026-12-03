CREATE TABLE derivative_pending_order (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES derivative_wallet(user_id) ON DELETE CASCADE,
    contract_id UUID NOT NULL REFERENCES derivative_contract(id),
    request_key UUID NOT NULL,
    action VARCHAR(16) NOT NULL CHECK (action IN ('OPEN_LONG','OPEN_SHORT','CLOSE')),
    lots INTEGER NOT NULL CHECK (lots BETWEEN 1 AND 100),
    kind VARCHAR(16) NOT NULL CHECK (kind IN ('LIMIT','STOP','TARGET')),
    threshold NUMERIC(20,6) NOT NULL CHECK (threshold > 0),
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','FILLED','CANCELLED','EXPIRED','REJECTED')),
    version INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    fill_id UUID REFERENCES derivative_fill(id) ON DELETE SET NULL,
    UNIQUE(user_id, request_key)
);
CREATE INDEX derivative_pending_scan ON derivative_pending_order(updated_at,id) WHERE status='PENDING';
CREATE INDEX derivative_pending_owner ON derivative_pending_order(user_id,created_at DESC,id);
CREATE INDEX derivative_fill_history ON derivative_fill(user_id,filled_at DESC,id DESC);
