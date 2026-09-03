package com.gihansa.gateway.policy;

import java.util.ArrayList;
import java.util.List;

import com.gihansa.gateway.model.CredentialType;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.websocket.ConnectionLease;
import com.gihansa.gateway.websocket.WebSocketLeaseManager;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class WebSocketAdmissionPolicy implements GatewayPolicy {
    private final PolicyRateLimitSupport limits;
    private final WebSocketLeaseManager leases;

    public WebSocketAdmissionPolicy(PolicyRateLimitSupport limits, WebSocketLeaseManager leases) {
        this.limits = limits;
        this.leases = leases;
    }

    @Override public PolicyPhase phase() { return PolicyPhase.TRAFFIC_CONTROL; }
    @Override public int order() { return 200; }

    @Override
    public Mono<PolicyContext> apply(PolicyContext context) {
        if (context.routeMatch().route().protocol() != GatewayProtocol.WEBSOCKET
                || context.identity().credentialType() == CredentialType.ANONYMOUS) {
            return Mono.just(context);
        }
        List<ConnectionLease> acquired = new ArrayList<>();
        return Flux.fromIterable(context.routeMatch().policies().traffic())
                .concatMap(named -> limits.enforce(context.exchange(),
                                "gateway:limit:ws:establish:" + named.id() + ":" + context.identity().clientId(),
                                named.policy().webSocket().establishments())
                        .then(leases.acquire(context.routeMatch().route().id() + ":" + named.id(),
                                named.policy().webSocket(), context.identity()))
                        .doOnNext(acquired::add))
                .then(Mono.fromSupplier(() -> {
                    context.exchange().getAttributes().put(WebSocketLeaseManager.LEASES_ATTRIBUTE,
                            List.copyOf(acquired));
                    return context;
                }))
                .onErrorResume(failure -> Flux.fromIterable(acquired).concatMap(leases::release).then(Mono.error(failure)));
    }
}
