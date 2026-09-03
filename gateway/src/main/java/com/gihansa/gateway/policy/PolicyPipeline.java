package com.gihansa.gateway.policy;

import reactor.core.publisher.Mono;

public interface PolicyPipeline {
    Mono<PolicyContext> execute(PolicyContext context);
}
