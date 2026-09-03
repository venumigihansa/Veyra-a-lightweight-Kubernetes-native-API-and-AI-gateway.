package com.gihansa.gateway.policy;

import com.gihansa.gateway.model.CredentialType;
import com.gihansa.gateway.model.GatewayProtocol;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class ClientRateLimitPolicy implements GatewayPolicy {
    private final ClientPolicyService clientPolicies;
    private final PolicyRateLimitSupport limits;

    public ClientRateLimitPolicy(ClientPolicyService clientPolicies, PolicyRateLimitSupport limits) {
        this.clientPolicies = clientPolicies;
        this.limits = limits;
    }

    @Override public PolicyPhase phase() { return PolicyPhase.TRAFFIC_CONTROL; }
    @Override public int order() { return 100; }

    @Override
    public Mono<PolicyContext> apply(PolicyContext context) {
        if (context.identity().credentialType() == CredentialType.ANONYMOUS
                || context.routeMatch().route().protocol() != GatewayProtocol.HTTP) {
            return Mono.just(context);
        }
        return clientPolicies.httpPolicy(context.identity().clientId())
                .flatMap(policy -> limits.enforce(context.exchange(),
                        "gateway:limit:client:" + context.identity().clientId(), policy))
                .thenReturn(context);
    }
}
