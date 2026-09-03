package com.gihansa.gateway.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import com.gihansa.gateway.error.GatewayException;
import com.gihansa.gateway.model.EffectivePolicies;
import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.ListenerDefinition;
import com.gihansa.gateway.model.LoadBalancingAlgorithm;
import com.gihansa.gateway.model.RouteDefinition;
import com.gihansa.gateway.model.RouteMatch;
import com.gihansa.gateway.model.ServiceDefinition;
import com.gihansa.gateway.model.TargetDefinition;
import com.gihansa.gateway.model.TlsMode;
import com.gihansa.gateway.model.UpstreamDefinition;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class WeightedRoundRobinTargetSelectorTest {

    @Test
    void distributesByWeightAndExcludesDisabledTargets() {
        var first = target("first", 3, true);
        var second = target("second", 1, true);
        var disabled = target("disabled", 100, false);
        var route = route(List.of(first, second, disabled));
        var selector = new WeightedRoundRobinTargetSelector();
        Map<String, AtomicInteger> counts = new ConcurrentHashMap<>();

        IntStream.range(0, 400).parallel().forEach(ignored -> counts
                .computeIfAbsent(selector.select(route).id(), key -> new AtomicInteger()).incrementAndGet());

        assertThat(counts.get("first").get()).isEqualTo(300);
        assertThat(counts.get("second").get()).isEqualTo(100);
        assertThat(counts).doesNotContainKey("disabled");
    }

    @Test
    void reportsNoEligibleTarget() {
        var selector = new WeightedRoundRobinTargetSelector();

        assertThatThrownBy(() -> selector.select(route(List.of(target("disabled", 1, false)))))
                .isInstanceOf(GatewayException.class)
                .extracting("code").isEqualTo("UPSTREAM_UNAVAILABLE");
    }

    private RouteMatch route(List<TargetDefinition> targets) {
        var listener = new ListenerDefinition("public", "0.0.0.0", 8080,
                Set.of(GatewayProtocol.HTTP), Set.of("*"), TlsMode.DISABLED, null);
        var service = new ServiceDefinition("orders", "orders", Duration.ofSeconds(1), Duration.ofSeconds(2));
        var upstream = new UpstreamDefinition("orders", LoadBalancingAlgorithm.WEIGHTED_ROUND_ROBIN);
        var definition = new RouteDefinition("orders", Set.of("public"), "orders", GatewayProtocol.HTTP,
                "/api/orders", Set.of(HttpMethod.GET), true, 100, 1024, Set.of(), Set.of(), List.of());
        var policies = new EffectivePolicies(null, null);
        var snapshot = new GatewayConfigurationSnapshot(Map.of("public", listener), Map.of("orders", service),
                Map.of("orders", upstream), Map.of("orders", targets), Map.of(), Map.of(), List.of(),
                Map.of("orders", policies),
                List.of(definition));
        return new RouteMatch(snapshot, listener, definition, service, upstream, policies);
    }

    private TargetDefinition target(String id, int weight, boolean enabled) {
        return new TargetDefinition(id, "orders", URI.create("http://" + id + ":8080/orders"), weight, enabled);
    }
}
