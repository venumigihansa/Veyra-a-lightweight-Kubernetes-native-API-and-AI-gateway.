package com.gihansa.gateway.routing;

import java.util.Locale;
import java.util.Optional;

import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.model.GatewayRequestContext;
import com.gihansa.gateway.model.ListenerDefinition;

public final class DefaultListenerResolver implements ListenerResolver {
    @Override
    public Optional<ListenerDefinition> resolve(
            GatewayRequestContext request, GatewayConfigurationSnapshot snapshot) {
        return snapshot.listenersById().values().stream()
                .filter(listener -> listener.port() == 0 || listener.port() == request.localPort())
                .filter(listener -> listener.protocols().contains(request.protocol()))
                .filter(listener -> listener.hostnames().stream().anyMatch(pattern -> matches(pattern, request.host())))
                .sorted(java.util.Comparator.<ListenerDefinition>comparingInt(l -> l.hostnames().stream()
                        .filter(h -> matches(h, request.host())).mapToInt(h -> "*".equals(h) ? 0 : h.startsWith("*.") ? h.length() : 10000 + h.length()).max().orElse(0))
                        .reversed().thenComparing(ListenerDefinition::id))
                .findFirst();
    }

    private boolean matches(String pattern, String host) {
        if ("*".equals(pattern)) {
            return true;
        }
        if (host == null) {
            return false;
        }
        String normalizedPattern = pattern.toLowerCase(Locale.ROOT);
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        if (normalizedPattern.startsWith("*.")) {
            String suffix = normalizedPattern.substring(1);
            return normalizedHost.endsWith(suffix) && normalizedHost.length() > suffix.length();
        }
        return normalizedPattern.equals(normalizedHost);
    }
}
