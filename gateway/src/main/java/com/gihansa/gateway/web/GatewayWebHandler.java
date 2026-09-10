package com.gihansa.gateway.web;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;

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
import org.springframework.http.HttpMethod;
import com.gihansa.gateway.error.GatewayException;
import com.gihansa.gateway.reliability.GatewayDrainManager;
import com.gihansa.gateway.observability.GatewayMetrics;
import io.micrometer.core.instrument.Timer;
import com.gihansa.gateway.llm.OpenAiProxyClient;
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
    private final GatewayDrainManager drain;
    private final GatewayMetrics metrics;
    private final OpenAiProxyClient openAi;
    @org.springframework.beans.factory.annotation.Value("${gateway.security.enabled:false}")
    private boolean securityEnabled;

    public GatewayWebHandler(RouteResolver routeResolver,
                             List<ProxyClient> proxyClients,
                             GatewayErrorHandler errorHandler,
                             RequestClassifier requestClassifier,
                             PolicyPipeline policyPipeline,
                             ConfigurationSnapshotStore snapshots,
                             ListenerResolver listenerResolver,
                             TargetSelector targetSelector,
                             UpstreamUriResolver uriResolver,
                             GatewayDrainManager drain,
                             GatewayMetrics metrics,
                             OpenAiProxyClient openAi) {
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
        this.drain = drain;
        this.metrics = metrics;
        this.openAi = openAi;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (isApplicationEndpoint(exchange.getRequest().getPath().value())) {
            return chain.filter(exchange);
        }
        if (!drain.acceptingTraffic()) return errorHandler.write(exchange,
                GatewayExceptions.upstreamUnavailable(), requestId(exchange.getRequest().getHeaders()));
        drain.requestStarted();
        Timer.Sample timer = metrics.start();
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
                .map(route -> {
                    if (route.route().apiRule() != null && (route.route().apiRule().blocked()
                            || !securityEnabled && (route.policies().authentication().mode() != com.gihansa.gateway.model.AuthenticationMode.PUBLIC
                            || !route.policies().traffic().isEmpty())))
                        return Mono.<Void>error(GatewayExceptions.upstreamUnavailable());
                    return policyPipeline.execute(PolicyContext.create(routedExchange, route))
                        .flatMap(policyContext -> {
                            routedExchange.getAttributes().put("gateway.route.id", route.route().id());
                            if (route.route().apiRule() != null && route.route().apiRule().blocked()) {
                                routedExchange.getResponse().setStatusCode(org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR);
                                return routedExchange.getResponse().setComplete();
                            }
                            if (com.gihansa.gateway.proxy.GatewayApiFilters.redirect(route.route(), routedExchange))
                                return routedExchange.getResponse().setComplete();
                            if (route.route().apiRule() != null && route.route().apiRule().backends().isEmpty()) {
                                routedExchange.getResponse().setStatusCode(org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR);
                                return routedExchange.getResponse().setComplete();
                            }
                            var target = targetSelector.select(route);
                            if (target.errorStatus() != 0) {
                                routedExchange.getResponse().setStatusCode(org.springframework.http.HttpStatusCode.valueOf(target.errorStatus()));
                                return routedExchange.getResponse().setComplete();
                            }
                            metrics.targetSelected(route.upstream().id(), target.id());
                            var uri = uriResolver.resolve(route.route(), target, context);
                            var request = new ProxyRequest(route, target, uri, policyContext.identity());
                            return openAi.supports(request) ? openAi.proxy(routedExchange, request)
                                    : proxyWithSafeRetry(routedExchange, context, request, protocol);
                        }); })
                .orElseGet(() -> Mono.error(GatewayExceptions.routeNotFound())))
                .onErrorResume(failure -> errorHandler.write(routedExchange, failure, requestId))
                .doFinally(signal -> {
                    drain.requestFinished();
                    int status = routedExchange.getResponse().getStatusCode() == null ? 500
                            : routedExchange.getResponse().getStatusCode().value();
                    metrics.complete(timer, routedExchange.getAttributeOrDefault("gateway.route.id", "unmatched"), status);
                });
    }

    private Mono<Void> proxyWithSafeRetry(ServerWebExchange exchange,
                                          com.gihansa.gateway.model.GatewayRequestContext context,
                                          ProxyRequest first,
                                          GatewayProtocol protocol) {
        Mono<Void> attempt = proxyClients.get(protocol).proxy(exchange, first);
        if (first.routeMatch().route().apiRule() != null || protocol != GatewayProtocol.HTTP || !Set.of(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS)
                .contains(exchange.getRequest().getMethod())) return attempt;
        return attempt.onErrorResume(failure -> {
            if (!(failure instanceof GatewayException gatewayFailure)
                    || !"BACKEND_UNAVAILABLE".equals(gatewayFailure.code())
                    || exchange.getResponse().isCommitted()) return Mono.error(failure);
            try {
                var secondTarget = targetSelector.select(first.routeMatch(), Set.of(first.target().id()));
                var secondUri = uriResolver.resolve(first.routeMatch().route(), secondTarget, context);
                return proxyClients.get(protocol).proxy(exchange, new ProxyRequest(
                        first.routeMatch(), secondTarget, secondUri, first.identity()));
            } catch (GatewayException noAlternative) {
                return Mono.error(failure);
            }
        });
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
