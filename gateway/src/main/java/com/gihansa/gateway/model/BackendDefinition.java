package com.gihansa.gateway.model;

import java.net.URI;
import java.time.Duration;

public record BackendDefinition(
        String id,
        URI baseUri,
        Duration connectTimeout,
        Duration responseTimeout) {
}
