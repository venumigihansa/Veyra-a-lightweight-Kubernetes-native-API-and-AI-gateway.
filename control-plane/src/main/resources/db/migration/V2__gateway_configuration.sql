CREATE SEQUENCE gateway_configuration_version_seq START WITH 1;

CREATE TABLE gateway_configuration_versions (
    id UUID PRIMARY KEY,
    version BIGINT UNIQUE,
    status VARCHAR(16) NOT NULL CHECK (status IN ('DRAFT', 'PUBLISHED', 'RETIRED')),
    document JSONB NOT NULL,
    checksum VARCHAR(64),
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMPTZ
);

CREATE INDEX gateway_configuration_status_idx
    ON gateway_configuration_versions(status, published_at DESC);
