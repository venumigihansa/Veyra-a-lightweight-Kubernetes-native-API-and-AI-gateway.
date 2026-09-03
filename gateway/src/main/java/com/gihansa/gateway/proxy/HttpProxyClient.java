package com.gihansa.gateway.proxy;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;

import com.gihansa.gateway.error.GatewayException;
import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.ResolvedRoute;
import com.gihansa.gateway.model.ClientIdentity;
import com.gihansa.gateway.policy.GatewayPolicyEnforcer;
import io.netty.channel.ConnectTimeoutException;
import io.netty.handler.timeout.ReadTimeoutException;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Component
public final class HttpProxyClient implements ProxyClient {
    private final WebClient webClient;

    public HttpProxyClient(WebClient gatewayWebClient) {
        this.webClient = gatewayWebClient;
    }

    @Override
    public GatewayProtocol protocol() {
        return GatewayProtocol.HTTP;
    }

    @Override
    public Mono<Void> proxy(ServerWebExchange exchange, ResolvedRoute resolved) {
        long contentLength = exchange.getRequest().getHeaders().getContentLength();
        long maximum = resolved.route().maxRequestBytes();
        if (contentLength > maximum) {
            return Mono.error(GatewayExceptions.requestTooLarge(maximum));
        }

        Flux<DataBuffer> body = RequestBodyLimiter.limit(exchange.getRequest().getBody(), maximum);
        return webClient.method(exchange.getRequest().getMethod())
                .uri(resolved.upstreamUri())
                .headers(headers -> {
                    ProxyHeaders.copyAllowed(exchange.getRequest().getHeaders(), headers,
                            resolved.route().requestHeaders());
                    headers.remove(HttpHeaders.HOST);
                    headers.remove(HttpHeaders.CONTENT_LENGTH);
                    addIdentityHeaders(exchange, headers);
                })
                .body(BodyInserters.fromDataBuffers(body))
                .exchangeToMono(response -> {
                    exchange.getResponse().setStatusCode(response.statusCode());
                    ProxyHeaders.copyAllowed(response.headers().asHttpHeaders(),
                            exchange.getResponse().getHeaders(), resolved.route().responseHeaders());
                    return exchange.getResponse().writeWith(response.bodyToFlux(DataBuffer.class));
                })
                .timeout(resolved.backend().responseTimeout())
                .onErrorMap(failure -> findGatewayException(failure) != null,
                        failure -> findGatewayException(failure))
                .onErrorMap(this::isTimeout, GatewayExceptions::timeout)
                .onErrorMap(this::isConnectionFailure, GatewayExceptions::badGateway);
    }

    private void addIdentityHeaders(ServerWebExchange exchange, HttpHeaders headers) {
        ClientIdentity identity = exchange.getAttribute(GatewayPolicyEnforcer.IDENTITY_ATTRIBUTE);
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
