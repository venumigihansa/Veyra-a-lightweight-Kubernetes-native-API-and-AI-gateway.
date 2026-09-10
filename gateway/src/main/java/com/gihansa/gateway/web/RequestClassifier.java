package com.gihansa.gateway.web;

import java.util.List;

import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.GatewayRequestContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

@Component
public final class RequestClassifier {

    public GatewayRequestContext classify(ServerWebExchange exchange) {
        var request = exchange.getRequest();
        return new GatewayRequestContext(
                isValidWebSocketUpgrade(exchange) ? GatewayProtocol.WEBSOCKET : GatewayProtocol.HTTP,
                request.getMethod(),
                request.getURI().getHost(),
                request.getLocalAddress() == null ? request.getURI().getPort() : request.getLocalAddress().getPort(),
                request.getURI().getRawPath(),
                request.getURI().getRawQuery(),
                request.getHeaders().headerNames().stream().collect(java.util.stream.Collectors.toMap(
                        name -> name.toLowerCase(java.util.Locale.ROOT), name -> request.getHeaders().getFirst(name), (a, b) -> a)),
                request.getQueryParams().toSingleValueMap());
    }

    private boolean isValidWebSocketUpgrade(ServerWebExchange exchange) {
        HttpHeaders headers = exchange.getRequest().getHeaders();
        String upgrade = headers.getUpgrade();
        List<String> connection = headers.getOrEmpty(HttpHeaders.CONNECTION);
        boolean connectionUpgrade = connection.stream()
                .flatMap(value -> List.of(value.split(",")).stream())
                .map(String::trim)
                .anyMatch("upgrade"::equalsIgnoreCase);
        return exchange.getRequest().getMethod() == HttpMethod.GET
                && "websocket".equalsIgnoreCase(upgrade)
                && connectionUpgrade
                && headers.getFirst("Sec-WebSocket-Key") != null;
    }
}
