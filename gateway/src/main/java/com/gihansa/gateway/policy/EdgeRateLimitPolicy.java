package com.gihansa.gateway.policy;

import com.gihansa.gateway.model.GatewayProtocol;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class EdgeRateLimitPolicy implements GatewayPolicy {
    private final PolicyRateLimitSupport limits;

    public EdgeRateLimitPolicy(PolicyRateLimitSupport limits) {
        this.limits = limits;
    }

    @Override public PolicyPhase phase() { return PolicyPhase.PRE_AUTHENTICATION; }
    @Override public int order() { return 100; }

    @Override
    public Mono<PolicyContext> apply(PolicyContext context) {
        if (context.routeMatch().route().protocol() != GatewayProtocol.HTTP) {
            return Mono.just(context);
        }
        return Flux.fromIterable(context.routeMatch().policies().traffic())
                .concatMap(named -> limits.enforce(context.exchange(),
                        "gateway:limit:traffic:" + named.id(), named.policy().requests()))
                .then(Mono.just(context));
    }
}
