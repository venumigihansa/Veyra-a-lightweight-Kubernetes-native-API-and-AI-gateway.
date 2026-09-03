package com.gihansa.gateway.policy;

import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.security.Authorizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class AuthorizationGatewayPolicy implements GatewayPolicy {
    private final Authorizer authorizer;

    public AuthorizationGatewayPolicy(Authorizer authorizer) {
        this.authorizer = authorizer;
    }

    @Override public PolicyPhase phase() { return PolicyPhase.AUTHORIZATION; }
    @Override public int order() { return 100; }

    @Override
    public Mono<PolicyContext> apply(PolicyContext context) {
        return authorizer.authorize(context.identity(), context.routeMatch().policies().authentication())
                .flatMap(decision -> decision.allowed() ? Mono.just(context)
                        : Mono.error(GatewayExceptions.forbidden()));
    }
}
