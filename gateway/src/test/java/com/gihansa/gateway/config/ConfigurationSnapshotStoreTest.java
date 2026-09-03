package com.gihansa.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.proxy.UpstreamClientRegistry;
import org.junit.jupiter.api.Test;

class ConfigurationSnapshotStoreTest {
    @Test void installsOnlyNewerVersionsAtomically() {
        var initial = mock(GatewayConfigurationSnapshot.class);
        var newer = mock(GatewayConfigurationSnapshot.class);
        var clients = mock(UpstreamClientRegistry.class);
        var store = new ConfigurationSnapshotStore(initial, clients);
        assertThat(store.install(2, newer, true)).isTrue();
        assertThat(store.install(1, initial, true)).isFalse();
        assertThat(store.current()).isSameAs(newer);
        assertThat(store.version()).isEqualTo(2);
        assertThat(store.hasControlPlaneSnapshot()).isTrue();
    }
}
