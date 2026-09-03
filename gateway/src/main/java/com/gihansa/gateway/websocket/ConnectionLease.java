package com.gihansa.gateway.websocket;

import java.time.Duration;

public record ConnectionLease(String key, String connectionId, Duration heartbeatInterval, Duration leaseDuration) {
}
