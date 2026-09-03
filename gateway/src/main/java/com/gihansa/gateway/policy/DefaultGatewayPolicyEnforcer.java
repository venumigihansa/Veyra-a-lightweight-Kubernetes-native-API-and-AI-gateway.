package com.gihansa.gateway.policy;

import java.time.Duration;

import com.gihansa.gateway.config.GatewaySecurityProperties;
import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.model.ClientIdentity;
import com.gihansa.gateway.model.GatewayProtocol;
import com.gihansa.gateway.model.RateLimitDecision;
import com.gihansa.gateway.model.ResolvedRoute;
import com.gihansa.gateway.model.TokenBucketPolicy;
import com.gihansa.gateway.ratelimit.RateLimitRequest;
import com.gihansa.gateway.ratelimit.RateLimiter;
import com.gihansa.gateway.security.Authenticator;
import com.gihansa.gateway.security.Authorizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import com.gihansa.gateway.websocket.WebSocketLeaseManager;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class DefaultGatewayPolicyEnforcer implements GatewayPolicyEnforcer {
    private final Authenticator authenticator;
    private final Authorizer authorizer;
    private final RateLimiter limiter;
    private final GatewaySecurityProperties properties;
    private final ClientPolicyService clientPolicies;
    private final WebSocketLeaseManager leases;

    public DefaultGatewayPolicyEnforcer(Authenticator authenticator, Authorizer authorizer,
                                        RateLimiter limiter, GatewaySecurityProperties properties,
                                        ClientPolicyService clientPolicies, WebSocketLeaseManager leases) {
        this.authenticator = authenticator;
        this.authorizer = authorizer;
        this.limiter = limiter;
        this.properties = properties;
        this.clientPolicies = clientPolicies;
        this.leases = leases;
    }

    @Override
    public Mono<ClientIdentity> enforce(ServerWebExchange exchange, ResolvedRoute route) {
        Mono<Void> edgeLimits = route.route().protocol() == GatewayProtocol.HTTP
                ? enforceLimit(exchange, "gateway:limit:global:http", properties.globalHttpLimit())
                    .then(enforceLimit(exchange, "gateway:limit:route:" + route.route().id(),
                            route.route().traffic().requests()))
                : Mono.empty();

        return edgeLimits.then(authenticator.authenticate(exchange, route.route().authentication()))
                .flatMap(identity -> authorizer.authorize(identity, route.route().authentication())
                        .flatMap(decision -> decision.allowed() ? Mono.just(identity)
                                : Mono.error(GatewayExceptions.forbidden())))
                .flatMap(identity -> validateWebSocketOrigin(exchange, route, identity)
                        .then(enforceIdentityLimit(exchange, route, identity))
                        .then(acquireLease(exchange, route, identity)).thenReturn(identity));
    }

    private Mono<Void> acquireLease(ServerWebExchange exchange, ResolvedRoute route, ClientIdentity identity) {
        if (route.route().protocol() != GatewayProtocol.WEBSOCKET) {
            return Mono.empty();
        }
        return leases.acquire(route, identity).doOnNext(lease -> exchange.getAttributes()
                .put(WebSocketLeaseManager.LEASE_ATTRIBUTE, lease)).then();
    }

    private Mono<Void> validateWebSocketOrigin(ServerWebExchange exchange, ResolvedRoute route,
                                               ClientIdentity identity) {
        if (route.route().protocol() != GatewayProtocol.WEBSOCKET
                || identity.credentialType() != com.gihansa.gateway.model.CredentialType.OIDC_SESSION) {
            return Mono.empty();
        }
        String origin = exchange.getRequest().getHeaders().getOrigin();
        return properties.allowedWebSocketOrigins().contains(origin) ? Mono.empty()
                : Mono.error(GatewayExceptions.forbidden());
    }

    private Mono<Void> enforceIdentityLimit(ServerWebExchange exchange, ResolvedRoute route,
                                            ClientIdentity identity) {
        if (identity.credentialType() == com.gihansa.gateway.model.CredentialType.ANONYMOUS) {
            return Mono.empty();
        }
        if (route.route().protocol() == GatewayProtocol.WEBSOCKET) {
            TokenBucketPolicy establishments = route.route().traffic().webSocket().establishments();
            return enforceLimit(exchange, "gateway:limit:ws:establish:" + route.route().id() + ":"
                    + identity.clientId(), establishments);
        }
        return clientPolicies.httpPolicy(identity.clientId()).flatMap(policy -> enforceLimit(exchange,
                "gateway:limit:client:" + identity.clientId(), policy));
    }

    private Mono<Void> enforceLimit(ServerWebExchange exchange, String key, TokenBucketPolicy policy) {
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
