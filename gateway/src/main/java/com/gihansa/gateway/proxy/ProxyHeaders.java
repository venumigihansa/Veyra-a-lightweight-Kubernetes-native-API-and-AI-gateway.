package com.gihansa.gateway.proxy;

import java.util.Locale;
import java.util.Set;

import org.springframework.http.HttpHeaders;

final class ProxyHeaders {
    private static final Set<String> HOP_BY_HOP = Set.of(
            "connection", "keep-alive", "proxy-authenticate", "proxy-authorization",
            "te", "trailer", "transfer-encoding", "upgrade", "host", "content-length");

    private ProxyHeaders() {
    }

    static void copyAllowed(HttpHeaders source, HttpHeaders target, Set<String> allowlist) {
        source.forEach((name, values) -> {
            String normalized = name.toLowerCase(Locale.ROOT);
            if (!HOP_BY_HOP.contains(normalized) && allowlist.contains(normalized)) {
                target.put(name, values);
            }
        });
    }
}
