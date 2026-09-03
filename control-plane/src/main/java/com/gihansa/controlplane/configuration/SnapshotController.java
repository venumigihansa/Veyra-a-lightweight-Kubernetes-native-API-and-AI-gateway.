package com.gihansa.controlplane.configuration;

import static com.gihansa.controlplane.configuration.ConfigurationModels.*;
import java.time.Instant;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/internal/v1/snapshots")
public final class SnapshotController {
    public static final String TOKEN_HEADER = "X-Gateway-Snapshot-Token";
    public static final String SIGNATURE_HEADER = "X-Snapshot-Signature";
    private final ConfigurationVersionService service;
    private final SnapshotSigner signer;

    public SnapshotController(ConfigurationVersionService service, SnapshotSigner signer) {
        this.service = service;
        this.signer = signer;
    }

    @GetMapping("/latest")
    Mono<ResponseEntity<SnapshotEnvelope>> latest(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String etag) {
        if (!signer.authenticates(token)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return service.active().switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND)))
                .map(active -> {
                    String quoted = "\"" + active.checksum() + "\"";
                    if (quoted.equals(etag)) return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                            .<SnapshotEnvelope>eTag(quoted).build();
                    SnapshotEnvelope body = new SnapshotEnvelope(active.version(), active.checksum(),
                            Instant.now(), active.document());
                    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).eTag(quoted)
                            .header(SIGNATURE_HEADER, signer.sign(active.version(), active.checksum())).body(body);
                });
    }
}
