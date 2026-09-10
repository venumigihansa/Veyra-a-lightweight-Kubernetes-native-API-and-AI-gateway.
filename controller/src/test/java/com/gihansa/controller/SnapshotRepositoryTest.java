package com.gihansa.controller;

import com.gihansa.gateway.kubernetes.GatewayApiConfiguration;
import com.gihansa.kubernetes.Resources;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class SnapshotRepositoryTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final JsonNode gateway = json.readTree("""
            {"metadata":{"name":"public","namespace":"apps","uid":"test-uid"}}
            """);

    @Test void revisionsSurviveRepositoryRestartAndObservedDeletionPublishesEmptySnapshot() {
        var resources = mock(Resources.class);
        var stored = new AtomicReference<JsonNode>();
        when(resources.get("ConfigMap", "apps", "mg-test-uid-snapshot")).thenAnswer(c -> stored.get());
        when(resources.create(any())).thenAnswer(c -> { stored.set(c.getArgument(0)); return stored.get(); });
        when(resources.replace(any())).thenAnswer(c -> { stored.set(c.getArgument(0)); return stored.get(); });
        var config = new GatewayApiConfiguration("test-uid", List.of(new GatewayApiConfiguration.Listener("http",80,8080,null,"HTTP",null)), List.of());
        var first = new SnapshotRepository(resources,json).publish(gateway,config);
        assertThat(first.revision()).isEqualTo(1);
        var restarted = new SnapshotRepository(resources,json);
        assertThat(restarted.publish(gateway,config)).isEqualTo(first);
        assertThat(restarted.publish(gateway,new GatewayApiConfiguration("test-uid",List.of(),List.of())).revision()).isEqualTo(2);
        verify(resources,times(1)).create(any());
        verify(resources,times(1)).replace(any());
    }

    @Test void ownerLabelAloneCannotAuthorizeAdoption() {
        var resources=mock(Resources.class);
        when(resources.get(anyString(),anyString(),anyString())).thenReturn(json.readTree("""
                {"metadata":{"labels":{"minigateway.io/gateway-uid":"test-uid"}}}
                """));
        assertThatThrownBy(() -> new SnapshotRepository(resources,json).publish(gateway,
                new GatewayApiConfiguration("test-uid",List.of(),List.of())))
                .isInstanceOf(IllegalStateException.class);
        verify(resources,never()).replace(any());
    }
}
