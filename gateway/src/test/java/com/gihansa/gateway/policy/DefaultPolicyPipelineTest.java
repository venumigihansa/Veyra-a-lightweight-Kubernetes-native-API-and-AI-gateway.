package com.gihansa.gateway.policy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

class DefaultPolicyPipelineTest {

    @Test
    void executesByPhaseThenOrder() {
        List<String> calls = new ArrayList<>();
        var pipeline = new DefaultPolicyPipeline(List.of(
                policy("traffic", PolicyPhase.TRAFFIC_CONTROL, 1, calls),
                policy("auth-late", PolicyPhase.AUTHENTICATION, 20, calls),
                policy("auth-early", PolicyPhase.AUTHENTICATION, 10, calls)));
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/").build());

        pipeline.execute(new PolicyContext(exchange, null, null)).block();

        assertThat(calls).containsExactly("auth-early", "auth-late", "traffic");
    }

    private GatewayPolicy policy(String name, PolicyPhase phase, int order, List<String> calls) {
        return new GatewayPolicy() {
            @Override public PolicyPhase phase() { return phase; }
            @Override public int order() { return order; }
            @Override public Mono<PolicyContext> apply(PolicyContext context) {
                calls.add(name);
                return Mono.just(context);
            }
        };
    }
}
