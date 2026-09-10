package com.gihansa.gateway.kubernetes;

import tools.jackson.databind.ObjectMapper;

/** Validate untrusted wire data before compiling or changing any runtime state. */
public final class SnapshotValidator {
    private SnapshotValidator() {}
    public static void validate(SnapshotEnvelope envelope,String gatewayUid,long currentVersion,
                                String currentChecksum,String signature,String secret,ObjectMapper json) {
        if (envelope == null || envelope.configuration() == null || envelope.schemaVersion() != 1
                || envelope.revision() <= 0 || envelope.revision() < currentVersion
                || !gatewayUid.equals(envelope.gatewayUid()) || !gatewayUid.equals(envelope.configuration().gatewayUid())
                || envelope.revision() == currentVersion && currentChecksum != null && !SnapshotIntegrity.equal(envelope.checksum(),currentChecksum)
                || !SnapshotIntegrity.equal(envelope.checksum(),SnapshotIntegrity.configurationChecksum(json,envelope.configuration()))
                || !SnapshotIntegrity.equal(signature,SnapshotIntegrity.signature(secret,gatewayUid,envelope.revision(),envelope.checksum())))
            throw new IllegalArgumentException("Snapshot validation failed");
    }
}
