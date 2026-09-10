package com.gihansa.gateway.proxy;

import java.util.Locale;
import java.util.Set;

import org.springframework.http.HttpHeaders;

final class ProxyHeaders {
    private static final Set<String> HOP_BY_HOP = Set.of(
            "connection", "keep-alive", "proxy-authenticate", "proxy-authorization",
            "te", "trailer", "transfer-encoding", "upgrade", "host", "content-length");
    private static final Set<String> RESERVED = Set.of(
            "authorization", "cookie", "x-api-key", "x-authenticated-client-id",
            "x-authenticated-subject", "x-authenticated-scopes", "x-authenticated-credential-type");

    private ProxyHeaders() {
    }

    static void copyAllowed(HttpHeaders source, HttpHeaders target, Set<String> allowlist) {
        source.forEach((name, values) -> {
            String normalized = name.toLowerCase(Locale.ROOT);
            if (!HOP_BY_HOP.contains(normalized) && !RESERVED.contains(normalized)
                    && !normalized.startsWith("x-authenticated-")
                    && !normalized.equals("forwarded") && !normalized.startsWith("x-forwarded-")
                    && !connectionTokens(source).contains(normalized) && (allowlist.contains("*") || allowlist.contains(normalized))) {
                target.put(name, values);
            }
        });
    }

    private static Set<String> connectionTokens(HttpHeaders headers) {
        var connection = headers.getOrEmpty(HttpHeaders.CONNECTION);
        if (connection.isEmpty()) {
            return Set.of();
        }
        return connection.stream().flatMap(value -> java.util.Arrays.stream(value.split(",")))
                .map(value -> value.trim().toLowerCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
}
