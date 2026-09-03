CREATE TABLE api_clients (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL UNIQUE,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    scopes TEXT[] NOT NULL DEFAULT '{}',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE api_credentials (
    key_id VARCHAR(64) PRIMARY KEY,
    client_id UUID NOT NULL REFERENCES api_clients(id) ON DELETE CASCADE,
    secret_hmac VARCHAR(128) NOT NULL,
    expires_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX api_credentials_client_idx ON api_credentials(client_id);

CREATE TABLE client_limit_overrides (
    client_id UUID NOT NULL REFERENCES api_clients(id) ON DELETE CASCADE,
    policy_key VARCHAR(80) NOT NULL,
    capacity BIGINT NOT NULL CHECK (capacity > 0),
    refill_tokens BIGINT NOT NULL CHECK (refill_tokens > 0),
    refill_period_ms BIGINT NOT NULL CHECK (refill_period_ms > 0),
    PRIMARY KEY (client_id, policy_key)
);

CREATE TABLE admin_audit_events (
    id UUID PRIMARY KEY,
    actor VARCHAR(255) NOT NULL,
    action VARCHAR(80) NOT NULL,
    target_type VARCHAR(80) NOT NULL,
    target_id VARCHAR(255) NOT NULL,
    request_id VARCHAR(128),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX admin_audit_events_target_idx ON admin_audit_events(target_type, target_id);
