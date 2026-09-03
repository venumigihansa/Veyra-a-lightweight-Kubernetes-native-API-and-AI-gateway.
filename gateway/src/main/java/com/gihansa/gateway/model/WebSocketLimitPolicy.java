package com.gihansa.gateway.model;

import java.time.Duration;

public record WebSocketLimitPolicy(
        TokenBucketPolicy establishments,
        int concurrentConnections,
        TokenBucketPolicy messages,
        Duration heartbeatInterval,
        Duration leaseDuration) {

    public static final WebSocketLimitPolicy DISABLED = new WebSocketLimitPolicy(
            null, 0, null, Duration.ofSeconds(20), Duration.ofSeconds(60));
}
