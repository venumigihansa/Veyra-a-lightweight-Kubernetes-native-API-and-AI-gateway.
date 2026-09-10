package com.gihansa.gateway.model;

public record GatewayError(
        String code,
        String message,
        int status,
        String requestId) {
}
