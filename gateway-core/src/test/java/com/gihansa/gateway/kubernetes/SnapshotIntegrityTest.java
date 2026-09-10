package com.gihansa.gateway.kubernetes;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class SnapshotIntegrityTest {
    @Test void roundTripChecksumAndSignatureBindGatewayAndRevision() {
        var json=JsonMapper.builder().build();
        var configuration=new GatewayApiConfiguration("uid",List.of(),List.of());
        var checksum=SnapshotIntegrity.configurationChecksum(json,configuration);
        assertThat(SnapshotIntegrity.configurationChecksum(json,json.readValue(json.writeValueAsString(configuration),GatewayApiConfiguration.class))).isEqualTo(checksum);
        String secret="local-test-only-32-characters-long-secret";
        var signature=SnapshotIntegrity.signature(secret,"uid",1,checksum);
        assertThat(SnapshotIntegrity.equal(signature,SnapshotIntegrity.signature(secret,"other",1,checksum))).isFalse();
        assertThat(SnapshotIntegrity.equal(signature,SnapshotIntegrity.signature(secret,"uid",2,checksum))).isFalse();
    }
}
