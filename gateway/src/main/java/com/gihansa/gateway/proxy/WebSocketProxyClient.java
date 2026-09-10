package com.gihansa.gateway.proxy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.error.GatewayException;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.ProxyRequest;
import com.gihansa.gateway.model.ClientIdentity;
import com.gihansa.gateway.ratelimit.RateLimitRequest;
import com.gihansa.gateway.ratelimit.RateLimiter;
import com.gihansa.gateway.websocket.ConnectionLease;
import com.gihansa.gateway.websocket.WebSocketLeaseManager;
import com.gihansa.gateway.security.CredentialStatusService;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import org.springframework.web.reactive.socket.server.WebSocketService;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import java.time.Duration;
import com.gihansa.gateway.reliability.GatewayDrainManager;

@Component
public final class WebSocketProxyClient implements ProxyClient {
    private static final Set<String> HANDSHAKE_HEADERS = Set.of(
            "authorization", "cookie", "origin", "x-request-id");

    private final WebSocketService webSocketService;
    private final UpstreamClientRegistry clients;
    private final RateLimiter rateLimiter;
    private final WebSocketLeaseManager leases;
    private final CredentialStatusService credentialStatus;
    private final GatewayDrainManager drain;

    public WebSocketProxyClient(WebSocketService webSocketService, RateLimiter rateLimiter,
                                WebSocketLeaseManager leases, CredentialStatusService credentialStatus,
                                UpstreamClientRegistry clients, GatewayDrainManager drain) {
        this.webSocketService = webSocketService;
        this.rateLimiter = rateLimiter;
        this.leases = leases;
        this.credentialStatus = credentialStatus;
        this.clients = clients;
        this.drain = drain;
    }

    @Override
    public GatewayProtocol protocol() {
        return GatewayProtocol.WEBSOCKET;
    }

    @Override
    public Mono<Void> proxy(ServerWebExchange exchange, ProxyRequest request) {
        WebSocketHandler downstreamHandler = new WebSocketHandler() {
            @Override
            public List<String> getSubProtocols() {
                return request.routeMatch().route().subprotocols();
            }

            @Override
            public Mono<Void> handle(WebSocketSession downstream) {
                HttpHeaders upstreamHeaders = new HttpHeaders();
                Set<String> allowedHeaders = request.routeMatch().route().requestHeaders().stream()
                        .filter(HANDSHAKE_HEADERS::contains)
                        .collect(java.util.stream.Collectors.toUnmodifiableSet());
                ProxyHeaders.copyAllowed(exchange.getRequest().getHeaders(), upstreamHeaders, allowedHeaders);
                addIdentityHeaders(request.identity(), upstreamHeaders);
                WebSocketHandler upstreamHandler = new WebSocketHandler() {
                    @Override
                    public List<String> getSubProtocols() {
                        String selected = downstream.getHandshakeInfo().getSubProtocol();
                        return selected == null ? List.of() : List.of(selected);
                    }

                    @Override
                    public Mono<Void> handle(WebSocketSession upstream) {
                        return relay(downstream, upstream, request);
                    }
                };
                Mono<Void> upstreamConnection = clients.webSocket(request.routeMatch())
                        .execute(request.upstreamUri(), upstreamHeaders, upstreamHandler)
                        .onErrorResume(GatewayException.class, Mono::error)
                        .onErrorResume(failure -> downstream.close(CloseStatus.SERVER_ERROR)
                                .then(Mono.error(GatewayExceptions.badGateway(failure))));
                List<ConnectionLease> activeLeases = leases(exchange);
                if (activeLeases.isEmpty()) {
                    return upstreamConnection;
                }
                Duration interval = activeLeases.stream().map(ConnectionLease::heartbeatInterval)
                        .min(Duration::compareTo).orElse(Duration.ofSeconds(20));
                Mono<Void> heartbeat = Flux.interval(interval)
                        .concatMap(ignored -> Flux.fromIterable(activeLeases).concatMap(leases::heartbeat).then()
                                .then(credentialStatus.isActive(request.identity()))
                                .flatMap(active -> active ? Mono.empty()
                                        : Mono.error(GatewayExceptions.unauthorized()))).then();
                return Mono.firstWithSignal(upstreamConnection, heartbeat)
                        .onErrorResume(failure -> {
                            CloseStatus status = failure instanceof com.gihansa.gateway.error.GatewayException gateway
                                    && ("AUTHENTICATION_REQUIRED".equals(gateway.code())
                                    || "INSUFFICIENT_SCOPE".equals(gateway.code()))
                                    ? CloseStatus.POLICY_VIOLATION : new CloseStatus(1013, "Try again later");
                            return downstream.isOpen() ? downstream.close(status) : Mono.empty();
                        });
            }
        };
        Mono<Void> connection = webSocketService.handleRequest(exchange, downstreamHandler);
        List<ConnectionLease> activeLeases = leases(exchange);
        if (activeLeases.isEmpty()) {
            return connection;
        }
        return Mono.usingWhen(Mono.just(activeLeases), ignored -> connection, this::releaseAll,
                (values, failure) -> releaseAll(values), this::releaseAll);
    }

    private Mono<Void> relay(WebSocketSession downstream, WebSocketSession upstream,
                             ProxyRequest request) {
        Mono<Void> toUpstream = upstream.send(downstream.receive()
                .concatMap(message -> authorizeMessage(request, message)
                        .thenReturn(copyMessage(upstream, message))));
        Mono<Void> toDownstream = downstream.send(upstream.receive()
                .map(message -> copyMessage(downstream, message)));

        Mono<Void> expiry = expiry(request.identity()).then(downstream.close(CloseStatus.POLICY_VIOLATION));
        Mono<Void> draining = Mono.firstWithSignal(drain.whenDraining(), drain.whenListenerRemoved(request.routeMatch().listener().id())).then(closeBoth(downstream, upstream,
                new CloseStatus(1012, "Service restart")));
        return Mono.firstWithSignal(toUpstream, toDownstream, expiry, draining)
                .then(Mono.defer(() -> closeBoth(downstream, upstream)))
                .onErrorResume(failure -> closeWithFailure(downstream, upstream, failure));
    }

    private Mono<Void> authorizeMessage(ProxyRequest request, WebSocketMessage message) {
        ClientIdentity identity = request.identity();
        if (message.getType() == WebSocketMessage.Type.PING || message.getType() == WebSocketMessage.Type.PONG
                || identity == null) {
            return Mono.empty();
        }
        return Flux.fromIterable(request.routeMatch().policies().traffic())
                .concatMap(named -> {
                    String key = "gateway:limit:ws:message:" + named.id() + ":" + identity.clientId();
                    return rateLimiter.evaluate(new RateLimitRequest(key, named.policy().webSocket().messages()))
                            .flatMap(decision -> decision.allowed() ? Mono.empty()
                                    : Mono.error(GatewayExceptions.tooManyRequests(Math.max(1,
                                    (long) Math.ceil(decision.retryAfter().toMillis() / 1000.0)))));
                }).then();
    }

    private Mono<Void> expiry(ClientIdentity identity) {
        if (identity == null || identity.expiresAt() == null) {
            return Mono.never();
        }
        Duration remaining = Duration.between(java.time.Instant.now(), identity.expiresAt());
        return remaining.isNegative() ? Mono.empty() : Mono.delay(remaining).then();
    }

    private Mono<Void> closeWithFailure(WebSocketSession downstream, WebSocketSession upstream, Throwable failure) {
        CloseStatus status = failure instanceof com.gihansa.gateway.error.GatewayException gateway
                && "RATE_LIMIT_EXCEEDED".equals(gateway.code()) ? CloseStatus.POLICY_VIOLATION
                : new CloseStatus(1013, "Try again later");
        Mono<Void> first = downstream.isOpen() ? downstream.close(status) : Mono.empty();
        Mono<Void> second = upstream.isOpen() ? upstream.close(status) : Mono.empty();
        return Mono.whenDelayError(first, second);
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

    @SuppressWarnings("unchecked")
    private List<ConnectionLease> leases(ServerWebExchange exchange) {
        List<ConnectionLease> values = exchange.getAttribute(WebSocketLeaseManager.LEASES_ATTRIBUTE);
        return values == null ? List.of() : values;
    }

    private Mono<Void> releaseAll(List<ConnectionLease> values) {
        return Flux.fromIterable(values).concatMap(leases::release).then();
    }

    private Mono<Void> closeBoth(WebSocketSession first, WebSocketSession second) {
        Mono<Void> closeFirst = first.isOpen() ? first.close() : Mono.empty();
        Mono<Void> closeSecond = second.isOpen() ? second.close() : Mono.empty();
        return Mono.whenDelayError(closeFirst, closeSecond);
    }

    private Mono<Void> closeBoth(WebSocketSession first, WebSocketSession second, CloseStatus status) {
        Mono<Void> closeFirst = first.isOpen() ? first.close(status) : Mono.empty();
        Mono<Void> closeSecond = second.isOpen() ? second.close(status) : Mono.empty();
        return Mono.whenDelayError(closeFirst, closeSecond);
    }

    private WebSocketMessage copyMessage(WebSocketSession target, WebSocketMessage source) {
        byte[] payload = bytes(source.getPayload());
        return switch (source.getType()) {
            case TEXT -> target.textMessage(new String(payload, StandardCharsets.UTF_8));
            case BINARY -> target.binaryMessage(factory -> factory.wrap(payload));
            case PING -> target.pingMessage(factory -> factory.wrap(payload));
            case PONG -> target.pongMessage(factory -> factory.wrap(payload));
        };
    }

    private byte[] bytes(DataBuffer buffer) {
        byte[] bytes = new byte[buffer.readableByteCount()];
        buffer.read(bytes);
        return bytes;
    }
}
