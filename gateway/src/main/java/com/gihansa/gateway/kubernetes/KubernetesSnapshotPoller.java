package com.gihansa.gateway.kubernetes;

import com.gihansa.gateway.config.ConfigurationSnapshotStore;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import tools.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.time.Duration;
import java.util.Map;

@Component
@ConditionalOnProperty(name="minigateway.kubernetes.enabled", havingValue="true")
public final class KubernetesSnapshotPoller {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(KubernetesSnapshotPoller.class);
    private final WebClient client;
    private final String uid, podUid, secret;
    private final ObjectMapper json;
    private final ConfigurationSnapshotStore snapshots;
    private final KubernetesListenerManager listeners;
    private String etag;
    private Disposable task;
    public KubernetesSnapshotPoller(@Value("${minigateway.kubernetes.controller-url}") String url,
            @Value("${minigateway.kubernetes.gateway-uid}") String uid, @Value("${POD_UID}") String podUid,
            @Value("${GATEWAY_SNAPSHOT_SECRET}") String secret, ObjectMapper json, ConfigurationSnapshotStore snapshots, KubernetesListenerManager listeners) throws Exception {
        if (!url.startsWith("https://")) throw new IllegalArgumentException("Controller transport must use HTTPS");
        this.uid = uid; this.podUid = podUid; this.secret = secret; this.json = json; this.snapshots = snapshots; this.listeners = listeners;
        var tls = io.netty.handler.ssl.SslContextBuilder.forClient().trustManager(Path.of("/var/run/controller-trust/ca.crt").toFile()).build();
        var http = reactor.netty.http.client.HttpClient.create().secure(ssl -> ssl.sslContext(tls)).responseTimeout(Duration.ofSeconds(4));
        this.client = WebClient.builder().baseUrl(url).clientConnector(new ReactorClientHttpConnector(http))
                .codecs(c -> c.defaultCodecs().maxInMemorySize(512 * 1024)).build();
    }
    @PostConstruct void start() {
        task = Flux.interval(Duration.ZERO, Duration.ofSeconds(5)).onBackpressureDrop()
                .concatMap(tick -> refresh().onErrorResume(error -> {
                    log.warn("Controller refresh failed; retaining revision {} ({})", snapshots.version(), error.getClass().getSimpleName());
                    if (error instanceof IllegalArgumentException) log.debug("Rejected runtime configuration: {}", error.getMessage());
                    return Mono.empty();
                })).subscribe();
    }
    Mono<Void> refresh() {
        return Mono.fromCallable(() -> Files.readString(Path.of("/var/run/controller-identity/token")).trim())
                .subscribeOn(Schedulers.boundedElastic()).flatMap(token -> {
                    var request = client.get().uri("/internal/v1/gateways/" + uid + "/snapshot").headers(h -> { h.setBearerAuth(token); if (etag != null) h.setIfNoneMatch(etag); });
                    return request.exchangeToMono(response -> {
                        if (response.statusCode().value() == 304) return Mono.fromCallable(() -> { listeners.rotateCertificates(); return true; }).subscribeOn(Schedulers.boundedElastic()).then();
                        if (!response.statusCode().is2xxSuccessful()) return response.createException().flatMap(Mono::error);
                        String signature = response.headers().asHttpHeaders().getFirst("X-Snapshot-Signature");
                        return response.bodyToMono(SnapshotEnvelope.class).publishOn(Schedulers.boundedElastic()).flatMap(envelope -> {
                            try {
                                var current = snapshots.state();
                                SnapshotValidator.validate(envelope,uid,current.version(),current.listeners() == null ? null
                                        : SnapshotIntegrity.configurationChecksum(json,current.listeners()),signature,secret,json);
                                listeners.install(envelope); etag = "\"" + envelope.checksum() + "\""; return Mono.<Void>empty(); }
                            catch (Exception error) { return Mono.error(error); }
                        });
                    }).then(Mono.defer(() -> snapshots.version() == 0 ? Mono.empty() : client.post()
                            .uri("/internal/v1/gateways/" + uid + "/acknowledgements").headers(h -> h.setBearerAuth(token))
                            .bodyValue(Map.of("podUid", podUid, "revision", snapshots.version(), "installed", true))
                            .retrieve().toBodilessEntity().then()));
                });
    }
    @PreDestroy void stop() { if (task != null) task.dispose(); }
}
