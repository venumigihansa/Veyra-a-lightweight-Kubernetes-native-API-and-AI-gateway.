package com.gihansa.gateway.ratelimit;

import java.time.Duration;
import java.util.List;

import com.gihansa.gateway.error.GatewayException;
import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.model.RateLimitDecision;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class RedisRateLimiter implements RateLimiter {
    private static final RedisScript<String> SCRIPT = RedisScript.of(
            new ClassPathResource("redis/token-bucket.lua"), String.class);
    private static final RedisScript<Long> REFUND_SCRIPT = RedisScript.of(
            new ClassPathResource("redis/token-refund.lua"), Long.class);

    private final ReactiveStringRedisTemplate redis;

    public RedisRateLimiter(ReactiveStringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public Mono<RateLimitDecision> evaluate(RateLimitRequest request) {
        if (request.policy() == null || !request.policy().enabled()) {
            return Mono.just(RateLimitDecision.unlimited());
        }
        long periodMillis = request.policy().refillPeriod().toMillis();
        return redis.execute(SCRIPT, List.of(request.key()),
                        Long.toString(request.policy().capacity()),
                        Long.toString(request.policy().refillTokens()),
                        Long.toString(periodMillis), Long.toString(request.cost()))
                .next()
                .map(value -> parse(value, request.policy().capacity()))
                .switchIfEmpty(Mono.error(new IllegalStateException("Redis limiter returned no decision")))
                .onErrorMap(failure -> !(failure instanceof GatewayException),
                        GatewayExceptions::rateLimiterUnavailable);
    }

    @Override
    public Mono<Void> refund(RateLimitRequest request) {
        if (request.cost() <= 0 || request.policy() == null) return Mono.empty();
        return redis.execute(REFUND_SCRIPT, List.of(request.key()),
                Long.toString(request.policy().capacity()), Long.toString(request.cost())).then();
    }

    private RateLimitDecision parse(String packed, long capacity) {
        String[] fields = packed.split(":", -1);
        if (fields.length != 4) {
            throw new IllegalStateException("Invalid Redis limiter decision");
        }
        return new RateLimitDecision("1".equals(fields[0]), capacity,
                Long.parseLong(fields[1]), Duration.ofMillis(Long.parseLong(fields[2])),
                Duration.ofMillis(Long.parseLong(fields[3])));
    }
}
