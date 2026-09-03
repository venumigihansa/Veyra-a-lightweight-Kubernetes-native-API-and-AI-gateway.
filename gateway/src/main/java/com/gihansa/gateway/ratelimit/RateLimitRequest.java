package com.gihansa.gateway.ratelimit;

import com.gihansa.gateway.model.TokenBucketPolicy;

public record RateLimitRequest(String key, TokenBucketPolicy policy, long cost) {
    public RateLimitRequest(String key, TokenBucketPolicy policy) {
        this(key, policy, 1);
    }
}
