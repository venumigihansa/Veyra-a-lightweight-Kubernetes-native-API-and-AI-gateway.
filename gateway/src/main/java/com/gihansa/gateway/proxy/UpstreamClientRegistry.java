package com.gihansa.gateway.proxy;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.model.RouteMatch;
import io.netty.channel.ChannelOption;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import reactor.netty.http.client.HttpClient;
import reactor.netty.resources.ConnectionProvider;

public final class UpstreamClientRegistry implements AutoCloseable {
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    public WebClient http(RouteMatch route) {
        return entry(route).webClient();
    }

    public ReactorNettyWebSocketClient webSocket(RouteMatch route) {
        return entry(route).webSocketClient();
    }

    public void reconcile(GatewayConfigurationSnapshot snapshot) {
        Set<String> active = snapshot.upstreamsById().keySet();
        entries.entrySet().removeIf(entry -> {
            if (active.contains(entry.getKey())) {
                return false;
            }
            retire(entry.getValue().provider());
            return true;
        });
    }

    private Entry entry(RouteMatch route) {
        String id = route.upstream().id();
        Duration timeout = route.service().connectTimeout();
        return entries.compute(id, (ignored, existing) -> {
            if (existing != null && existing.connectTimeout().equals(timeout)) {
                return existing;
            }
            if (existing != null) {
                retire(existing.provider());
            }
            return create(id, timeout);
        });
    }

    private Entry create(String upstreamId, Duration connectTimeout) {
        ConnectionProvider provider = ConnectionProvider.builder("gateway-" + upstreamId)
                .maxConnections(200)
                .pendingAcquireMaxCount(400)
                .pendingAcquireTimeout(Duration.ofSeconds(2))
                .maxIdleTime(Duration.ofSeconds(30))
                .build();
        int connectTimeoutMillis = Math.toIntExact(connectTimeout.toMillis());
        HttpClient client = HttpClient.create(provider)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, connectTimeoutMillis);
        WebClient webClient = WebClient.builder()
                .clientConnector(new ReactorClientHttpConnector(client))
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(64 * 1024))
                .build();
        return new Entry(connectTimeout, provider, webClient, new ReactorNettyWebSocketClient(client));
    }

    private void retire(ConnectionProvider provider) {
        reactor.core.publisher.Mono.delay(Duration.ofSeconds(30))
                .then(provider.disposeLater())
                .subscribe();
    }

    @Override
    public void close() {
        entries.values().forEach(entry -> entry.provider().dispose());
        entries.clear();
    }

    private record Entry(Duration connectTimeout, ConnectionProvider provider, WebClient webClient,
                         ReactorNettyWebSocketClient webSocketClient) {
    }
}
