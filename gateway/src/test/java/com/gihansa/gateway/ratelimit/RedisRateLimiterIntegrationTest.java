package com.gihansa.gateway.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import com.gihansa.gateway.model.TokenBucketPolicy;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers(disabledWithoutDocker = true)
class RedisRateLimiterIntegrationTest {
    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:8.2-alpine"))
            .withExposedPorts(6379);

    static LettuceConnectionFactory connections;
    static RedisRateLimiter firstReplica;
    static RedisRateLimiter secondReplica;

    @BeforeAll
    static void connect() {
        connections = new LettuceConnectionFactory(REDIS.getHost(), REDIS.getMappedPort(6379));
        connections.afterPropertiesSet();
        var template = new ReactiveStringRedisTemplate(connections);
        firstReplica = new RedisRateLimiter(template);
        secondReplica = new RedisRateLimiter(template);
    }

    @AfterAll
    static void disconnect() {
        if (connections != null) connections.destroy();
    }

    @Test
    void replicasConsumeTheSameAtomicBucket() {
        var policy = new TokenBucketPolicy(2, 1, Duration.ofHours(1));
        var request = new RateLimitRequest("test:shared-bucket", policy);

        assertThat(firstReplica.evaluate(request).block().allowed()).isTrue();
        assertThat(secondReplica.evaluate(request).block().allowed()).isTrue();
        var rejected = firstReplica.evaluate(request).block();

        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.remaining()).isZero();
        assertThat(rejected.retryAfter()).isPositive();
    }
}
