package com.gihansa.gateway.policy;

import java.util.Comparator;
import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class DefaultPolicyPipeline implements PolicyPipeline {
    private final List<GatewayPolicy> policies;

    public DefaultPolicyPipeline(List<GatewayPolicy> policies) {
        this.policies = policies.stream()
                .sorted(Comparator.comparing(GatewayPolicy::phase)
                        .thenComparingInt(GatewayPolicy::order)
                        .thenComparing(policy -> policy.getClass().getName()))
                .toList();
    }

    @Override
    public Mono<PolicyContext> execute(PolicyContext context) {
        Mono<PolicyContext> result = Mono.just(context);
        for (GatewayPolicy policy : policies) {
            result = result.flatMap(policy::apply);
        }
        return result;
    }
}
