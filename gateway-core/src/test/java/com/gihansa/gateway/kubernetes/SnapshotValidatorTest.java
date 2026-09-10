package com.gihansa.gateway.kubernetes;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.time.Instant;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class SnapshotValidatorTest {
    private final JsonMapper json=JsonMapper.builder().build();
    private final String secret="test-only-snapshot-secret-with-32-characters";
    private final GatewayApiConfiguration config=new GatewayApiConfiguration("gateway",List.of(),List.of());
    private final String checksum=SnapshotIntegrity.configurationChecksum(json,config);
    private SnapshotEnvelope envelope(long version){return new SnapshotEnvelope(1,"gateway",version,checksum,Instant.now(),config);}
    private String signature(long version){return SnapshotIntegrity.signature(secret,"gateway",version,checksum);}
    @Test void acceptsAuthenticatedNewVersionAndIdempotentReplayOnly() {
        assertThatCode(()->SnapshotValidator.validate(envelope(2),"gateway",1,null,signature(2),secret,json)).doesNotThrowAnyException();
        assertThatCode(()->SnapshotValidator.validate(envelope(2),"gateway",2,checksum,signature(2),secret,json)).doesNotThrowAnyException();
        assertThatThrownBy(()->SnapshotValidator.validate(envelope(2),"gateway",2,"different",signature(2),secret,json)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void rejectsOldRevisionWrongGatewayAndForgedSignature() {
        assertThatThrownBy(()->SnapshotValidator.validate(envelope(1),"gateway",2,null,signature(1),secret,json)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->SnapshotValidator.validate(envelope(2),"other",1,null,signature(2),secret,json)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->SnapshotValidator.validate(envelope(2),"gateway",1,null,"forged",secret,json)).isInstanceOf(IllegalArgumentException.class);
    }
}
