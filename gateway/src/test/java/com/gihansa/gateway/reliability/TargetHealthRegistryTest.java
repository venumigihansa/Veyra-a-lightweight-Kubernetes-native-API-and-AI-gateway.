package com.gihansa.gateway.reliability;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;

class TargetHealthRegistryTest {
    @Test void requiresThreeFailuresAndRecoversOnSuccess() {
        var health = new TargetHealthRegistry();
        health.failure("orders-1"); health.failure("orders-1");
        assertThat(health.isEligible("orders-1")).isTrue();
        health.failure("orders-1");
        assertThat(health.isEligible("orders-1")).isFalse();
        health.success("orders-1");
        assertThat(health.isEligible("orders-1")).isTrue();
    }
}
