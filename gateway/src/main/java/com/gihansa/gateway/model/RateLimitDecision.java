package com.gihansa.gateway.model;

import java.time.Duration;

public record RateLimitDecision(boolean allowed, long limit, long remaining,
                                Duration retryAfter, Duration resetAfter) {
    public static RateLimitDecision unlimited() {
        return new RateLimitDecision(true, Long.MAX_VALUE, Long.MAX_VALUE, Duration.ZERO, Duration.ZERO);
    }
}
