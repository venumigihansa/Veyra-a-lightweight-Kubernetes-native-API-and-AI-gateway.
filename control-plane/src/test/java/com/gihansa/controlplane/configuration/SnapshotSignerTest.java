package com.gihansa.controlplane.configuration;

import static org.assertj.core.api.Assertions.assertThat;
import com.gihansa.controlplane.config.ConfigurationDistributionProperties;
import org.junit.jupiter.api.Test;

class SnapshotSignerTest {
    @Test void signsDeterministicallyAndAuthenticatesWithoutStringEquality() {
        var signer = new SnapshotSigner(new ConfigurationDistributionProperties(
                "01234567890123456789012345678901"));
        assertThat(signer.sign(7, "abc")).isEqualTo(signer.sign(7, "abc"));
        assertThat(signer.sign(8, "abc")).isNotEqualTo(signer.sign(7, "abc"));
        assertThat(signer.authenticates("01234567890123456789012345678901")).isTrue();
        assertThat(signer.authenticates("wrong")).isFalse();
    }
}
