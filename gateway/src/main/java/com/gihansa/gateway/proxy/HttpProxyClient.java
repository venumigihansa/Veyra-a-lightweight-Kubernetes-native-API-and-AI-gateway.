package com.gihansa.gateway.proxy;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;

import com.gihansa.gateway.error.GatewayException;
import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.ProxyRequest;
import com.gihansa.gateway.model.ClientIdentity;
import io.netty.channel.ConnectTimeoutException;
import io.netty.handler.timeout.ReadTimeoutException;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import com.gihansa.gateway.reliability.TargetHealthRegistry;
import com.gihansa.gateway.reliability.TargetCircuitBreakers;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;

@Component
public final class HttpProxyClient implements ProxyClient {
    private final UpstreamClientRegistry clients;
    private final TargetHealthRegistry health;
    private final TargetCircuitBreakers circuitBreakers;

    public HttpProxyClient(UpstreamClientRegistry clients, TargetHealthRegistry health,
                           TargetCircuitBreakers circuitBreakers) {
        this.clients = clients;
        this.health = health;
        this.circuitBreakers = circuitBreakers;
    }

    @Override
    public GatewayProtocol protocol() {
        return GatewayProtocol.HTTP;
    }

    @Override
    public Mono<Void> proxy(ServerWebExchange exchange, ProxyRequest request) {
        long contentLength = exchange.getRequest().getHeaders().getContentLength();
        long maximum = request.routeMatch().route().maxRequestBytes();
        if (contentLength > maximum) {
            return Mono.error(GatewayExceptions.requestTooLarge(maximum));
        }

        var validated = reactor.core.publisher.Sinks.<Void>empty();
        if (contentLength <= 0 && !exchange.getRequest().getHeaders().containsHeader(HttpHeaders.TRANSFER_ENCODING))
            validated.tryEmitEmpty();
        Flux<DataBuffer> body = RequestBodyLimiter.limit(exchange.getRequest().getBody(), maximum)
                .doOnComplete(() -> validated.tryEmitEmpty())
                .doOnError(validated::tryEmitError)
                .doOnCancel(() -> validated.tryEmitError(GatewayExceptions.badGateway(
                        new IllegalStateException("Backend stopped consuming the request body"))));
        return clients.http(request.routeMatch()).method(exchange.getRequest().getMethod())
                .uri(request.upstreamUri())
                .headers(headers -> {
                    ProxyHeaders.copyAllowed(exchange.getRequest().getHeaders(), headers,
                            request.routeMatch().route().requestHeaders());
                    headers.remove(HttpHeaders.HOST);
                    // Routing authority and connection destination are separate: preserve the
                    // caller's HTTP authority, but always connect to the configured target URI.
                    if (request.routeMatch().route().apiRule() != null) {
                        String host = exchange.getRequest().getHeaders().getFirst(HttpHeaders.HOST);
                        if (host != null) headers.set(HttpHeaders.HOST, host);
                    }
                    headers.remove(HttpHeaders.CONTENT_LENGTH);
                    GatewayApiFilters.headers(request.routeMatch().route(), "requestHeaderModifier", headers);
                    if (request.routeMatch().route().apiRule() != null) for (var filter : request.routeMatch().route().apiRule().filters())
                        if (filter.path("urlRewrite").has("hostname")) headers.set(HttpHeaders.HOST, filter.path("urlRewrite").path("hostname").asText());
                    addIdentityHeaders(request.identity(), headers);
                })
                .body(BodyInserters.fromDataBuffers(body))
                .exchangeToMono(response -> validated.asMono().then(Mono.defer(() -> {
                    exchange.getResponse().setStatusCode(response.statusCode());
                    ProxyHeaders.copyAllowed(response.headers().asHttpHeaders(),
                            exchange.getResponse().getHeaders(), request.routeMatch().route().responseHeaders());
                    GatewayApiFilters.headers(request.routeMatch().route(), "responseHeaderModifier", exchange.getResponse().getHeaders());
                    return exchange.getResponse().writeWith(response.bodyToFlux(DataBuffer.class));
                })))
                .timeout(request.routeMatch().service().responseTimeout())
                .transformDeferred(CircuitBreakerOperator.of(circuitBreakers.forTarget(request.target())))
                .doOnSuccess(ignored -> health.success(request.target().id()))
                .doOnError(ignored -> health.failure(request.target().id()))
                .onErrorMap(CallNotPermittedException.class, ignored -> GatewayExceptions.upstreamUnavailable())
                .onErrorMap(failure -> findGatewayException(failure) != null,
                        failure -> findGatewayException(failure))
                .onErrorMap(this::isTimeout, GatewayExceptions::timeout)
                .onErrorMap(this::isConnectionFailure, GatewayExceptions::badGateway);
    }

    private void addIdentityHeaders(ClientIdentity identity, HttpHeaders headers) {
        if (identity == null || identity.credentialType() == com.gihansa.gateway.model.CredentialType.ANONYMOUS) {
            return;
        }
        headers.set("X-Authenticated-Client-Id", identity.clientId());
        headers.set("X-Authenticated-Subject", identity.subject());
        headers.set("X-Authenticated-Scopes", String.join(" ", identity.scopes()));
        headers.set("X-Authenticated-Credential-Type", identity.credentialType().name());
    }

    private boolean isTimeout(Throwable failure) {
        return failure instanceof TimeoutException
                || failure instanceof ReadTimeoutException
                || rootCause(failure) instanceof ReadTimeoutException;
    }

    private boolean isConnectionFailure(Throwable failure) {
        if (failure instanceof GatewayException) {
            return false;
        }
        Throwable cause = rootCause(failure);
        return failure instanceof WebClientRequestException
                || cause instanceof ConnectException
                || cause instanceof ConnectTimeoutException;
    }

    private static GatewayException findGatewayException(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof GatewayException gatewayException) {
                return gatewayException;
            }
            if (current.getCause() == current) {
                return null;
            }
            current = current.getCause();
        }
        return null;
    }

    private static Throwable rootCause(Throwable failure) {
        Throwable current = failure;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }
}
