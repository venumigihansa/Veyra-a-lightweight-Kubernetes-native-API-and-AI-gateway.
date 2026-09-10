package com.gihansa.gateway.model;

public record TrafficPolicy(TokenBucketPolicy requests, WebSocketLimitPolicy webSocket) {
    public static final TrafficPolicy DISABLED = new TrafficPolicy(null, WebSocketLimitPolicy.DISABLED);

    public TrafficPolicy {
        webSocket = webSocket == null ? WebSocketLimitPolicy.DISABLED : webSocket;
    }
}
