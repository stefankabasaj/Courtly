-- Transactional replay state for simulated payments.
CREATE TABLE courtly.payment_idempotency (
    scope VARCHAR(100) NOT NULL,
    request_key VARCHAR(100) NOT NULL,
    fingerprint VARCHAR(255) NOT NULL,
    response TEXT,
    expires_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (scope, request_key)
);
CREATE INDEX idx_payment_idempotency_expiry ON courtly.payment_idempotency (expires_at);
