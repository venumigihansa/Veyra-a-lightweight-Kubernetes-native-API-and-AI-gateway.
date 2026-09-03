package com.gihansa.gateway.web;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.gihansa.gateway.config.ConfigurationSnapshotStore;
import com.gihansa.gateway.error.GatewayErrorHandler;
import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.ProxyRequest;
import com.gihansa.gateway.proxy.ProxyClient;
import com.gihansa.gateway.policy.PolicyContext;
import com.gihansa.gateway.policy.PolicyPipeline;
import com.gihansa.gateway.routing.ListenerResolver;
import com.gihansa.gateway.routing.RouteResolver;
import com.gihansa.gateway.routing.TargetSelector;
import com.gihansa.gateway.routing.UpstreamUriResolver;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;

import reactor.core.publisher.Mono;

@Component
@Order(0)
public final class GatewayWebHandler implements WebFilter {
    private final RouteResolver routeResolver;
    private final Map<GatewayProtocol, ProxyClient> proxyClients;
    private final GatewayErrorHandler errorHandler;
    private final RequestClassifier requestClassifier;
    private final PolicyPipeline policyPipeline;
    private final ConfigurationSnapshotStore snapshots;
    private final ListenerResolver listenerResolver;
    private final TargetSelector targetSelector;
    private final UpstreamUriResolver uriResolver;

    public GatewayWebHandler(RouteResolver routeResolver,
                             List<ProxyClient> proxyClients,
                             GatewayErrorHandler errorHandler,
                             RequestClassifier requestClassifier,
                             PolicyPipeline policyPipeline,
                             ConfigurationSnapshotStore snapshots,
                             ListenerResolver listenerResolver,
                             TargetSelector targetSelector,
                             UpstreamUriResolver uriResolver) {
        this.routeResolver = routeResolver;
        this.proxyClients = new EnumMap<>(GatewayProtocol.class);
        proxyClients.forEach(client -> this.proxyClients.put(client.protocol(), client));
        this.errorHandler = errorHandler;
        this.requestClassifier = requestClassifier;
        this.policyPipeline = policyPipeline;
        this.snapshots = snapshots;
        this.listenerResolver = listenerResolver;
        this.targetSelector = targetSelector;
        this.uriResolver = uriResolver;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (isApplicationEndpoint(exchange.getRequest().getPath().value())) {
            return chain.filter(exchange);
        }
        String requestId = requestId(exchange.getRequest().getHeaders());
        ServerWebExchange routedExchange = exchange.mutate()
                .request(request -> request.header("X-Request-Id", requestId))
                .build();
        routedExchange.getResponse().getHeaders().set("X-Request-Id", requestId);
        var context = requestClassifier.classify(routedExchange);
        GatewayProtocol protocol = context.protocol();
        var snapshot = snapshots.current();

        return Mono.defer(() -> listenerResolver.resolve(context, snapshot)
                .flatMap(listener -> routeResolver.resolve(context, listener, snapshot))
                .map(route -> policyPipeline.execute(PolicyContext.create(routedExchange, route))
                        .flatMap(policyContext -> {
                            var target = targetSelector.select(route);
                            var uri = uriResolver.resolve(route.route(), target, context);
                            var request = new ProxyRequest(route, target, uri, policyContext.identity());
                            return proxyClients.get(protocol).proxy(routedExchange, request);
                        }))
                .orElseGet(() -> Mono.error(GatewayExceptions.routeNotFound())))
                .onErrorResume(failure -> errorHandler.write(routedExchange, failure, requestId));
    }

    private String requestId(HttpHeaders headers) {
        String provided = headers.getFirst("X-Request-Id");
        return provided != null && provided.matches("[A-Za-z0-9._-]{1,128}")
                ? provided : UUID.randomUUID().toString();
    }

    private boolean isApplicationEndpoint(String path) {
        return path.startsWith("/actuator/");
    }
}
