package com.gihansa.gateway.kubernetes;

import com.gihansa.gateway.config.ConfigurationSnapshotStore;
import io.netty.handler.ssl.SslContextBuilder;
import io.netty.handler.ssl.SslProvider;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.server.reactive.HttpHandler;
import org.springframework.http.server.reactive.ReactorHttpHandlerAdapter;
import org.springframework.stereotype.Component;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Physical listeners share the application WebFlux pipeline; management stays on Boot's private port. */
@Component
@ConditionalOnProperty(name="minigateway.kubernetes.enabled", havingValue="true")
public final class KubernetesListenerManager {
    private record Bound(String protocol, DisposableServer server) {}
    private record Certificate(String checksum, reactor.netty.tcp.SslProvider provider) {}
    private final Map<Integer,Bound> servers = new HashMap<>();
    private final Map<String,Certificate> certificates = new ConcurrentHashMap<>();
    private final ConfigurationSnapshotStore snapshots;
    private final ObjectProvider<HttpHandler> handlers;
    private final Path certificateRoot;
    private final com.gihansa.gateway.reliability.GatewayDrainManager drain;
    private final Map<Integer,Set<reactor.netty.Connection>> connections = new ConcurrentHashMap<>();
    public KubernetesListenerManager(ConfigurationSnapshotStore snapshots, ObjectProvider<HttpHandler> handlers,
            @org.springframework.beans.factory.annotation.Value("${minigateway.kubernetes.certificate-root:/var/run/gateway-certs}") String certificateRoot,
            com.gihansa.gateway.reliability.GatewayDrainManager drain) {
        this.snapshots = snapshots; this.handlers = handlers; this.certificateRoot = Path.of(certificateRoot).toAbsolutePath().normalize();
        this.drain = drain;
    }
    public synchronized void install(SnapshotEnvelope envelope) throws Exception {
        if (envelope.revision() <= snapshots.version()) return;
        var configuration = envelope.configuration();
        var compiled = new GatewayApiCompiler().compile(configuration);
        for (var listener : configuration.listeners()) if ("HTTPS".equals(listener.protocol())) certificate(listener.certificateDirectory());
        Map<Integer,String> desired = new LinkedHashMap<>();
        for (var l : configuration.listeners()) {
            String old = desired.putIfAbsent(l.containerPort(), l.protocol());
            if (old != null && !old.equals(l.protocol())) throw new IllegalArgumentException("Conflicting protocols on one port");
            if (servers.containsKey(l.containerPort()) && !servers.get(l.containerPort()).protocol().equals(l.protocol()))
                throw new IllegalArgumentException("Changing a live listener protocol requires a new port");
        }
        List<Integer> added = new ArrayList<>();
        try {
            for (var entry : desired.entrySet()) if (!servers.containsKey(entry.getKey())) {
                int port = entry.getKey();
                var activeConnections = ConcurrentHashMap.<reactor.netty.Connection>newKeySet();
                connections.put(port,activeConnections);
                HttpServer server = HttpServer.create().host("0.0.0.0").port(port)
                        .doOnConnection(connection -> { activeConnections.add(connection); connection.onDispose().doFinally(signal -> activeConnections.remove(connection)).subscribe(); })
                        .handle((request, response) -> request.uri().startsWith("/actuator/")
                                ? response.status(404).send() : new ReactorHttpHandlerAdapter(handlers.getObject()).apply(request,response));
                if ("HTTPS".equals(entry.getValue())) {
                    var fallback = configuration.listeners().stream().filter(l -> l.containerPort() == port).findFirst().orElseThrow();
                    server = server.secure(ssl -> ssl.sslContext(certificates.get(fallback.certificateDirectory()).provider().getSslContext())
                            .setSniAsyncMappings((hostname, promise) -> {
                                var active = snapshots.state().listeners();
                                if (active == null) return promise.setFailure(new IllegalStateException("No installed TLS configuration"));
                                var listener = active.listeners().stream().filter(l -> l.containerPort() == port && matches(l.hostname(), hostname))
                                        .sorted(Comparator.comparingInt((GatewayApiConfiguration.Listener l) -> l.hostname() == null ? 0 : l.hostname().startsWith("*.") ? l.hostname().length() : 10000 + l.hostname().length()).reversed())
                                        .findFirst();
                                if (listener.isEmpty()) return promise.setFailure(new IllegalStateException("No permitted TLS listener"));
                                var cert = certificates.get(listener.get().certificateDirectory());
                                return cert == null ? promise.setFailure(new IllegalStateException("Certificate unavailable")) : promise.setSuccess(cert.provider());
                            }));
                }
                servers.put(port, new Bound(entry.getValue(), server.bindNow(Duration.ofSeconds(10)))); added.add(port);
            }
            snapshots.install(envelope.revision(), compiled, true, configuration);
            drain.retainListeners(configuration.listeners().stream().map(GatewayApiConfiguration.Listener::name).collect(java.util.stream.Collectors.toSet()));
        } catch (Exception failure) {
            for (int port : added) servers.remove(port).server().dispose();
            throw failure;
        }
        for (int port : new ArrayList<>(servers.keySet())) if (!desired.containsKey(port)) {
            servers.remove(port).server().dispose();
            var retiring = connections.remove(port);
            if (retiring != null) reactor.core.publisher.Mono.delay(Duration.ofSeconds(30)).subscribe(ignored -> retiring.forEach(reactor.netty.Connection::dispose));
        }
        certificates.keySet().removeIf(path -> configuration.listeners().stream().noneMatch(l -> path.equals(l.certificateDirectory())));
    }
    public synchronized void rotateCertificates() throws Exception {
        var active = snapshots.state().listeners();
        if (active != null) for (var listener : active.listeners()) if ("HTTPS".equals(listener.protocol())) certificate(listener.certificateDirectory());
    }
    private void certificate(String directory) throws Exception {
        Path path = Path.of(directory).toAbsolutePath().normalize();
        if (!path.startsWith(certificateRoot)) throw new IllegalArgumentException("Invalid certificate mount");
        // Resolve Kubernetes' atomic ..data symlink once so certificate/key belong to the same Secret projection.
        Path cert = path.resolveSibling(path.getFileName() + ".crt").toRealPath();
        Path key = cert.resolveSibling(path.getFileName() + ".key");
        String hash = SnapshotIntegrity.checksum(Base64.getEncoder().encodeToString(Files.readAllBytes(cert)) + Base64.getEncoder().encodeToString(Files.readAllBytes(key)));
        if (certificates.containsKey(directory) && certificates.get(directory).checksum().equals(hash)) return;
        var context = SslContextBuilder.forServer(cert.toFile(), key.toFile()).sslProvider(SslProvider.JDK).protocols("TLSv1.2", "TLSv1.3").build();
        certificates.put(directory, new Certificate(hash, reactor.netty.tcp.SslProvider.builder().sslContext(context).build()));
    }
    private static boolean matches(String pattern, String host) { return pattern == null || host != null && (pattern.equalsIgnoreCase(host)
            || pattern.startsWith("*.") && host.toLowerCase(Locale.ROOT).endsWith(pattern.substring(1).toLowerCase(Locale.ROOT))); }
    @PreDestroy synchronized void stop() {
        drain.beginDrain();
        servers.values().forEach(server -> server.server().dispose()); servers.clear();
        if (drain.activeRequests() > 0) reactor.core.publisher.Flux.interval(Duration.ofMillis(100)).take(Duration.ofSeconds(30))
                .takeUntil(ignored -> drain.activeRequests() == 0).blockLast();
        connections.values().forEach(values -> values.forEach(reactor.netty.Connection::dispose)); connections.clear();
    }
}
