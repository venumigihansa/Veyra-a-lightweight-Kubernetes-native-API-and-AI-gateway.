package com.gihansa.gateway.config;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="minigateway.kubernetes.enabled", havingValue="false", matchIfMissing=true)
public final class ControlPlaneSnapshotPoller {
    private static final Logger log = LoggerFactory.getLogger(ControlPlaneSnapshotPoller.class);
    private static final String TOKEN_HEADER = "X-Gateway-Snapshot-Token";
    private static final String SIGNATURE_HEADER = "X-Snapshot-Signature";

    private final GatewayControlPlaneProperties properties;
    private final WebClient client;
    private final ObjectMapper json;
    private final GatewayConfigurationCompiler compiler;
    private final ConfigurationSnapshotStore snapshots;
    private final AtomicReference<String> etag = new AtomicReference<>();
    private Disposable polling;

    public ControlPlaneSnapshotPoller(GatewayControlPlaneProperties properties, WebClient.Builder webClient,
                                      ObjectMapper json, GatewayConfigurationCompiler compiler,
                                      ConfigurationSnapshotStore snapshots) {
        this.properties = properties;
        this.client = webClient.baseUrl(properties.url().toString()).build();
        this.json = json;
        this.compiler = compiler;
        this.snapshots = snapshots;
    }

    @PostConstruct
    void start() {
        if (!properties.enabled()) return;
        polling = Flux.interval(java.time.Duration.ZERO, properties.pollingInterval())
                .concatMap(ignored -> refresh().onErrorResume(failure -> {
                    log.warn("Gateway snapshot refresh failed; retaining version {}: {}",
                            snapshots.version(), failure.getMessage());
                    return Mono.empty();
                })).subscribe();
    }

    Mono<Void> refresh() {
        WebClient.RequestHeadersSpec<?> request = client.get().uri("/internal/v1/snapshots/latest")
                .header(TOKEN_HEADER, properties.sharedSecret());
        String currentEtag = etag.get();
        if (currentEtag != null) request = request.header(HttpHeaders.IF_NONE_MATCH, currentEtag);
        return request.exchangeToMono(response -> {
            if (response.statusCode() == HttpStatus.NOT_MODIFIED) return Mono.<Void>empty();
            if (!response.statusCode().is2xxSuccessful())
                return response.createException().flatMap(exception -> Mono.<Void>error(exception));
            String signature = response.headers().asHttpHeaders().getFirst(SIGNATURE_HEADER);
            String responseEtag = response.headers().asHttpHeaders().getETag();
            return response.bodyToMono(SnapshotEnvelope.class).flatMap(envelope -> {
                verify(envelope, signature);
                GatewayProperties raw = json.convertValue(envelope.configuration(), GatewayProperties.class);
                boolean installed = snapshots.install(envelope.version(), compiler.compile(raw), true);
                if (installed) {
                    etag.set(responseEtag);
                    log.info("Installed gateway configuration snapshot version {}", envelope.version());
                }
                return Mono.<Void>empty();
            });
        });
    }

    private void verify(SnapshotEnvelope envelope, String signature) {
        if (properties.sharedSecret().length() < 32) throw new IllegalStateException("Snapshot secret is too short");
        String actualChecksum = sha256(envelope.configuration().toString());
        if (!MessageDigest.isEqual(actualChecksum.getBytes(StandardCharsets.UTF_8),
                envelope.checksum().getBytes(StandardCharsets.UTF_8)))
            throw new IllegalArgumentException("Snapshot checksum is invalid");
        String expected = hmac(envelope.version() + ":" + envelope.checksum());
        if (signature == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8)))
            throw new IllegalArgumentException("Snapshot signature is invalid");
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException failure) { throw new IllegalStateException(failure); }
    }

    private String hmac(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(properties.sharedSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException failure) { throw new IllegalStateException(failure); }
    }

    @PreDestroy void stop() { if (polling != null) polling.dispose(); }

    record SnapshotEnvelope(long version, String checksum, Instant issuedAt, JsonNode configuration) {}
}
