package com.gihansa.gateway.products;

import java.util.Map;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.web.reactive.HandlerMapping;
import org.springframework.web.reactive.handler.SimpleUrlHandlerMapping;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import org.springframework.web.reactive.socket.server.support.WebSocketHandlerAdapter;

@Configuration
class WebSocketConfiguration {

    @Bean
    HandlerMapping webSocketMapping() {
        SimpleUrlHandlerMapping mapping = new SimpleUrlHandlerMapping();
        mapping.setOrder(-1);
        mapping.setUrlMap(Map.of("/ws/echo", (WebSocketHandler) session ->
                session.send(session.receive().map(message -> copyMessage(session, message)))));
        return mapping;
    }

    @Bean
    WebSocketHandlerAdapter webSocketHandlerAdapter() {
        return new WebSocketHandlerAdapter();
    }

    private static WebSocketMessage copyMessage(WebSocketSession target, WebSocketMessage source) {
        byte[] payload = bytes(source.getPayload());
        return switch (source.getType()) {
            case TEXT -> target.textMessage(new String(payload, java.nio.charset.StandardCharsets.UTF_8));
            case BINARY -> target.binaryMessage(factory -> factory.wrap(payload));
            case PING -> target.pingMessage(factory -> factory.wrap(payload));
            case PONG -> target.pongMessage(factory -> factory.wrap(payload));
        };
    }

    private static byte[] bytes(DataBuffer buffer) {
        byte[] bytes = new byte[buffer.readableByteCount()];
        buffer.read(bytes);
        return bytes;
    }
}
