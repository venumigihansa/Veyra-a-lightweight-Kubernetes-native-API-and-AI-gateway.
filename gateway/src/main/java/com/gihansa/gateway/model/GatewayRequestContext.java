package com.gihansa.gateway.model;

import org.springframework.http.HttpMethod;

public record GatewayRequestContext(
        GatewayProtocol protocol,
        HttpMethod method,
        String rawPath,
        String rawQuery) {
}
