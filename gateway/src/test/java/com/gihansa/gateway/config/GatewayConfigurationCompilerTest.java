package com.gihansa.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import com.gihansa.gateway.model.AuthenticationMode;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.LoadBalancingAlgorithm;
import com.gihansa.gateway.model.PolicyScope;
import com.gihansa.gateway.model.PolicyType;
import com.gihansa.gateway.model.TlsMode;
import com.gihansa.gateway.model.TokenBucketPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;

class GatewayConfigurationCompilerTest {
    private final GatewayConfigurationCompiler compiler = new GatewayConfigurationCompiler();

    @Test
    void applicationYamlBindsAndCompiles() throws Exception {
        var environment = new StandardEnvironment();
        var sources = new YamlPropertySourceLoader().load("gateway", new ClassPathResource("application.yml"));
        environment.getPropertySources().addFirst(sources.getFirst());

        GatewayProperties properties = Binder.get(environment).bind("gateway", GatewayProperties.class).get();
        var snapshot = compiler.compile(properties);

        assertThat(snapshot.listenersById()).containsKey("public");
        assertThat(snapshot.servicesById()).containsKeys("orders", "products", "notifications");
        assertThat(snapshot.policyBindings()).hasSize(9);
    }

    @Test
    void compilesImmutableRelationships() {
        var snapshot = compiler.compile(properties("orders"));

        assertThat(snapshot.servicesById().get("orders").upstreamId()).isEqualTo("orders");
        assertThat(snapshot.targetsByUpstreamId().get("orders")).hasSize(1);
        assertThat(snapshot.routes()).extracting(route -> route.serviceId()).containsExactly("orders");
        assertThatThrownBy(() -> snapshot.routes().add(snapshot.routes().getFirst()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsUnknownServicesAndProtocolIncompatibleTargets() {
        assertThatThrownBy(() -> compiler.compile(properties("missing")))
                .hasMessageContaining("Unknown service");

        GatewayProperties base = properties("orders");
        var wrongTarget = new GatewayProperties.Target("orders-1", "orders",
                URI.create("ws://localhost:8081/orders"), 100, true);
        assertThatThrownBy(() -> compiler.compile(copy(base, base.routes(), List.of(wrongTarget),
                base.authenticationPolicies(), base.policyBindings())))
                .hasMessageContaining("scheme does not match");
    }

    @Test
    void rejectsMissingEnabledTargetsAndDuplicateIds() {
        GatewayProperties base = properties("orders");
        var disabled = new GatewayProperties.Target("orders-1", "orders",
                URI.create("http://localhost:8081/orders"), 100, false);
        assertThatThrownBy(() -> compiler.compile(copy(base, base.routes(), List.of(disabled),
                base.authenticationPolicies(), base.policyBindings())))
                .hasMessageContaining("enabled target");

        assertThatThrownBy(() -> compiler.compile(new GatewayProperties(
                base.listeners(), base.services(),
                List.of(base.upstreams().getFirst(), base.upstreams().getFirst()), base.targets(), base.routes(),
                base.authenticationPolicies(), base.trafficPolicies(), base.policyBindings())))
                .hasMessageContaining("Duplicate upstream id");
    }

    @Test
    void rejectsConflictingAuthenticationBindingsAtSameScope() {
        GatewayProperties base = properties("orders");
        var policies = List.of(
                new GatewayProperties.Authentication("first", AuthenticationMode.JWT, Set.of("orders.read")),
                new GatewayProperties.Authentication("second", AuthenticationMode.API_KEY, Set.of("orders.read")));
        var bindings = List.of(
                new GatewayProperties.Binding("first", PolicyType.AUTHENTICATION, "first",
                        PolicyScope.ROUTE, "orders", 1, true),
                new GatewayProperties.Binding("second", PolicyType.AUTHENTICATION, "second",
                        PolicyScope.ROUTE, "orders", 2, true));

        assertThatThrownBy(() -> compiler.compile(copy(base, base.routes(), base.targets(), policies, bindings)))
                .hasMessageContaining("Conflicting authentication policies");
    }

    @Test
    void routeAuthenticationOverridesGlobalWhileTrafficPoliciesAccumulate() {
        GatewayProperties base = properties("orders");
        var authentication = List.of(
                new GatewayProperties.Authentication("global-auth", AuthenticationMode.JWT, Set.of("global")),
                new GatewayProperties.Authentication("route-auth", AuthenticationMode.API_KEY, Set.of("orders")));
        var traffic = List.of(
                new GatewayProperties.Traffic("global-traffic",
                        new TokenBucketPolicy(100, 100, Duration.ofSeconds(1)), null),
                new GatewayProperties.Traffic("route-traffic",
                        new TokenBucketPolicy(10, 10, Duration.ofSeconds(1)), null));
        var bindings = List.of(
                new GatewayProperties.Binding("global-auth", PolicyType.AUTHENTICATION, "global-auth",
                        PolicyScope.GLOBAL, null, 1, true),
                new GatewayProperties.Binding("route-auth", PolicyType.AUTHENTICATION, "route-auth",
                        PolicyScope.ROUTE, "orders", 1, true),
                new GatewayProperties.Binding("global-traffic", PolicyType.TRAFFIC, "global-traffic",
                        PolicyScope.GLOBAL, null, 1, true),
                new GatewayProperties.Binding("route-traffic", PolicyType.TRAFFIC, "route-traffic",
                        PolicyScope.ROUTE, "orders", 2, true));
        var properties = new GatewayProperties(base.listeners(), base.services(), base.upstreams(), base.targets(),
                base.routes(), authentication, traffic, bindings);

        var effective = compiler.compile(properties).policiesByRouteId().get("orders");

        assertThat(effective.authentication().mode()).isEqualTo(AuthenticationMode.API_KEY);
        assertThat(effective.traffic()).extracting(policy -> policy.id())
                .containsExactly("global-traffic", "route-traffic");
    }

    private GatewayProperties properties(String serviceId) {
        return new GatewayProperties(
                List.of(new GatewayProperties.Listener("public", "0.0.0.0", 8080,
                        Set.of(GatewayProtocol.HTTP, GatewayProtocol.WEBSOCKET), Set.of("*"), TlsMode.DISABLED)),
                List.of(new GatewayProperties.Service("orders", "orders",
                        Duration.ofSeconds(1), Duration.ofSeconds(2))),
                List.of(new GatewayProperties.Upstream("orders", LoadBalancingAlgorithm.WEIGHTED_ROUND_ROBIN)),
                List.of(new GatewayProperties.Target("orders-1", "orders",
                        URI.create("http://localhost:8081/orders"), 100, true)),
                List.of(new GatewayProperties.Route("orders", Set.of("public"), serviceId,
                        GatewayProtocol.HTTP, "/api/orders", Set.of(HttpMethod.GET), true, 100, 1024,
                        Set.of(), Set.of(), List.of())),
                List.of(), List.of(), List.of());
    }

    private GatewayProperties copy(GatewayProperties base, List<GatewayProperties.Route> routes,
                                   List<GatewayProperties.Target> targets,
                                   List<GatewayProperties.Authentication> authentication,
                                   List<GatewayProperties.Binding> bindings) {
        return new GatewayProperties(base.listeners(), base.services(), base.upstreams(), targets, routes,
                authentication, base.trafficPolicies(), bindings);
    }
}
