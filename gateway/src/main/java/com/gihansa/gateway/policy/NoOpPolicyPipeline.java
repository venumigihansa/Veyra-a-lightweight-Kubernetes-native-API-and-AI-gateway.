package com.gihansa.gateway.policy;

import com.gihansa.gateway.model.ClientIdentity;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "false", matchIfMissing = true)
public final class NoOpPolicyPipeline implements PolicyPipeline {
    @Override
    public Mono<PolicyContext> execute(PolicyContext context) {
        return Mono.just(context.withIdentity(ClientIdentity.anonymous()));
    }
}
