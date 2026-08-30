package com.gihansa.gateway.proxy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.ResolvedRoute;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import org.springframework.web.reactive.socket.server.WebSocketService;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

@Component
public final class WebSocketProxyClient implements ProxyClient {
    private static final Set<String> HANDSHAKE_HEADERS = Set.of(
            "authorization", "cookie", "origin", "x-request-id");

    private final WebSocketService webSocketService;
    private final ReactorNettyWebSocketClient client;

    public WebSocketProxyClient(WebSocketService webSocketService) {
        this.webSocketService = webSocketService;
        this.client = new ReactorNettyWebSocketClient();
    }

    @Override
    public GatewayProtocol protocol() {
        return GatewayProtocol.WEBSOCKET;
    }

    @Override
    public Mono<Void> proxy(ServerWebExchange exchange, ResolvedRoute route) {
        WebSocketHandler downstreamHandler = new WebSocketHandler() {
            @Override
            public List<String> getSubProtocols() {
                return route.route().subprotocols();
            }

            @Override
            public Mono<Void> handle(WebSocketSession downstream) {
                HttpHeaders upstreamHeaders = new HttpHeaders();
                ProxyHeaders.copyAllowed(exchange.getRequest().getHeaders(), upstreamHeaders, HANDSHAKE_HEADERS);
                WebSocketHandler upstreamHandler = new WebSocketHandler() {
                    @Override
                    public List<String> getSubProtocols() {
                        String selected = downstream.getHandshakeInfo().getSubProtocol();
                        return selected == null ? List.of() : List.of(selected);
                    }

                    @Override
                    public Mono<Void> handle(WebSocketSession upstream) {
                        return relay(downstream, upstream);
                    }
                };
                return client.execute(route.upstreamUri(), upstreamHeaders, upstreamHandler)
                        .onErrorResume(failure -> downstream.close(CloseStatus.SERVER_ERROR)
                                .then(Mono.error(GatewayExceptions.badGateway(failure))));
            }
        };
        return webSocketService.handleRequest(exchange, downstreamHandler);
    }

    private Mono<Void> relay(WebSocketSession downstream, WebSocketSession upstream) {
        Mono<Void> toUpstream = upstream.send(downstream.receive()
                .map(message -> copyMessage(upstream, message)));
        Mono<Void> toDownstream = downstream.send(upstream.receive()
                .map(message -> copyMessage(downstream, message)));

        return Mono.firstWithSignal(toUpstream, toDownstream)
                .then(Mono.defer(() -> closeBoth(downstream, upstream)))
                .onErrorResume(failure -> closeBoth(downstream, upstream).then(Mono.error(failure)));
    }

    private Mono<Void> closeBoth(WebSocketSession first, WebSocketSession second) {
        Mono<Void> closeFirst = first.isOpen() ? first.close() : Mono.empty();
        Mono<Void> closeSecond = second.isOpen() ? second.close() : Mono.empty();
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
