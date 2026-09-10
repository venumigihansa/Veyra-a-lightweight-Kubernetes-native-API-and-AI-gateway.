package com.gihansa.gateway.kubernetes;

import java.time.Instant;

public record SnapshotEnvelope(int schemaVersion, String gatewayUid, long revision, String checksum,
                               Instant issuedAt, GatewayApiConfiguration configuration) {}
