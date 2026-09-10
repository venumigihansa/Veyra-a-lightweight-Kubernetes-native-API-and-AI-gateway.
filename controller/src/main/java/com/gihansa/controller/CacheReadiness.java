package com.gihansa.controller;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component("controllerCache")
public class CacheReadiness implements HealthIndicator {
    private final ResourceCache cache;
    public CacheReadiness(ResourceCache cache) { this.cache=cache; }
    @Override public Health health() { return cache.synced() ? Health.up().build() : Health.down().withDetail("reason","Resource caches have not synchronized").build(); }
}
