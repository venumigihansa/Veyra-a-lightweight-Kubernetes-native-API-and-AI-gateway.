package com.gihansa.gateway.policy;

import reactor.core.publisher.Mono;

public interface GatewayPolicy {
    PolicyPhase phase();
    int order();
    Mono<PolicyContext> apply(PolicyContext context);
}
