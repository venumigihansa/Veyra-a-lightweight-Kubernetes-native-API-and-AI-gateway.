package com.gihansa.gateway.policy;

import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.model.RateLimitDecision;
import com.gihansa.gateway.model.TokenBucketPolicy;
import com.gihansa.gateway.ratelimit.RateLimitRequest;
import com.gihansa.gateway.ratelimit.RateLimiter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
final class PolicyRateLimitSupport {
    private final RateLimiter limiter;

    PolicyRateLimitSupport(RateLimiter limiter) {
        this.limiter = limiter;
    }

    Mono<Void> enforce(ServerWebExchange exchange, String key, TokenBucketPolicy policy) {
        return limiter.evaluate(new RateLimitRequest(key, policy)).flatMap(decision -> {
            if (decision.limit() != Long.MAX_VALUE) {
                writeHeaders(exchange, decision);
            }
            if (!decision.allowed()) {
                long seconds = Math.max(1, (long) Math.ceil(decision.retryAfter().toMillis() / 1000.0));
                exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
                return Mono.error(GatewayExceptions.tooManyRequests(seconds));
            }
            return Mono.empty();
        });
    }

    private void writeHeaders(ServerWebExchange exchange, RateLimitDecision decision) {
        HttpHeaders headers = exchange.getResponse().getHeaders();
        long currentRemaining = parse(headers.getFirst("RateLimit-Remaining"), Long.MAX_VALUE);
        if (decision.remaining() <= currentRemaining) {
            headers.set("RateLimit-Limit", Long.toString(decision.limit()));
            headers.set("RateLimit-Remaining", Long.toString(decision.remaining()));
            headers.set("RateLimit-Reset", Long.toString(Math.max(0,
                    (long) Math.ceil(decision.resetAfter().toMillis() / 1000.0))));
        }
    }

    private long parse(String value, long fallback) {
        try {
            return value == null ? fallback : Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
