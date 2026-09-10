package com.gihansa.gateway.model;

import org.springframework.http.HttpMethod;

public record GatewayRequestContext(
        GatewayProtocol protocol,
        HttpMethod method,
        String host,
        int localPort,
        String rawPath,
        String rawQuery,
        java.util.Map<String, String> headers,
        java.util.Map<String, String> queryParams) {
    public GatewayRequestContext { headers = java.util.Map.copyOf(headers); queryParams = java.util.Map.copyOf(queryParams); }
    public GatewayRequestContext(GatewayProtocol protocol, HttpMethod method, String host, int localPort, String rawPath, String rawQuery) {
        this(protocol, method, host, localPort, rawPath, rawQuery, java.util.Map.of(), java.util.Map.of());
    }
}
