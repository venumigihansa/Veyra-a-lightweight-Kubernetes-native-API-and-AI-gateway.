package com.gihansa.gateway.model;

import java.time.Duration;

public record ServiceDefinition(
        String id,
        String upstreamId,
        Duration connectTimeout,
        Duration responseTimeout) {
}
