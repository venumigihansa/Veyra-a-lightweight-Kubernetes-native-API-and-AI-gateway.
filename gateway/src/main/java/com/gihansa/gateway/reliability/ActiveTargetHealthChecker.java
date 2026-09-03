package com.gihansa.gateway.reliability;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import com.gihansa.gateway.config.ConfigurationSnapshotStore;
import com.gihansa.gateway.model.TargetDefinition;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Component
public final class ActiveTargetHealthChecker {
    private final ConfigurationSnapshotStore snapshots;
    private final TargetHealthRegistry health;
    private final WebClient client;
    private Disposable checks;

    public ActiveTargetHealthChecker(ConfigurationSnapshotStore snapshots, TargetHealthRegistry health,
                                     WebClient.Builder builder) {
        this.snapshots = snapshots; this.health = health; this.client = builder.build();
    }

    @PostConstruct void start() {
        checks = Flux.interval(Duration.ofSeconds(5), Duration.ofSeconds(10))
                .concatMap(ignored -> checkAll()).subscribe();
    }

    Mono<Void> checkAll() {
        Set<String> seen = new HashSet<>();
        return Flux.fromIterable(snapshots.current().targetsByUpstreamId().values())
                .flatMapIterable(targets -> targets).filter(TargetDefinition::enabled)
                .filter(target -> seen.add(target.id()))
                .filter(target -> Set.of("http", "https").contains(target.baseUri().getScheme()))
                .flatMap(this::check, 8).then();
    }

    private Mono<Void> check(TargetDefinition target) {
        return client.head().uri(target.baseUri()).exchangeToMono(response -> {
            if (response.statusCode().is5xxServerError()) health.failure(target.id());
            else health.success(target.id());
            return response.releaseBody();
        }).timeout(Duration.ofSeconds(2)).onErrorResume(failure -> {
            health.failure(target.id()); return Mono.empty();
        });
    }

    @PreDestroy void stop() { if (checks != null) checks.dispose(); }
}
