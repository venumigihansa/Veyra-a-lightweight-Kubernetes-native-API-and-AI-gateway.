package com.gihansa.gateway.policy;

import com.gihansa.gateway.security.Authenticator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class AuthenticationGatewayPolicy implements GatewayPolicy {
    private final Authenticator authenticator;

    public AuthenticationGatewayPolicy(Authenticator authenticator) {
        this.authenticator = authenticator;
    }

    @Override public PolicyPhase phase() { return PolicyPhase.AUTHENTICATION; }
    @Override public int order() { return 100; }

    @Override
    public Mono<PolicyContext> apply(PolicyContext context) {
        return authenticator.authenticate(context.exchange(), context.routeMatch().policies().authentication())
                .map(context::withIdentity);
    }
}
