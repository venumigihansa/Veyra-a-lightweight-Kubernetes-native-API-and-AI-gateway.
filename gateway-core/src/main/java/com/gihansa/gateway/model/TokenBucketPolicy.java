package com.gihansa.gateway.model;

import java.time.Duration;

public record TokenBucketPolicy(long capacity, long refillTokens, Duration refillPeriod) {
    public boolean enabled() {
        return capacity > 0 && refillTokens > 0 && refillPeriod != null && !refillPeriod.isNegative()
                && !refillPeriod.isZero();
    }
}
