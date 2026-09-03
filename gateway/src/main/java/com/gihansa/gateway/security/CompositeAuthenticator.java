package com.gihansa.gateway.security;

import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import com.gihansa.gateway.config.GatewaySecurityProperties;
import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.model.AuthenticationMode;
import com.gihansa.gateway.model.AuthenticationPolicy;
import com.gihansa.gateway.model.ClientIdentity;
import com.gihansa.gateway.model.CredentialType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class CompositeAuthenticator implements Authenticator {
    private final ApiKeyService apiKeys;
    private final GatewaySecurityProperties properties;

    public CompositeAuthenticator(ApiKeyService apiKeys, GatewaySecurityProperties properties) {
        this.apiKeys = apiKeys;
        this.properties = properties;
    }

    @Override
    public Mono<ClientIdentity> authenticate(ServerWebExchange exchange, AuthenticationPolicy policy) {
        if (policy.mode() == AuthenticationMode.PUBLIC) {
            return Mono.just(ClientIdentity.anonymous());
        }
        String apiKey = exchange.getRequest().getHeaders().getFirst(properties.apiKeyHeader());
        Mono<ClientIdentity> oidc = exchange.getPrincipal()
                .ofType(Authentication.class)
                .filter(Authentication::isAuthenticated)
                .map(this::identity);

        return switch (policy.mode()) {
            case API_KEY -> apiKey == null ? Mono.error(GatewayExceptions.unauthorized()) : apiKeys.authenticate(apiKey);
            case JWT -> oidc.switchIfEmpty(Mono.error(GatewayExceptions.unauthorized()));
            case API_KEY_OR_JWT -> {
                if (apiKey != null) {
                    yield oidc.hasElement().flatMap(hasOidc -> hasOidc
                            ? Mono.error(GatewayExceptions.unauthorized()) : apiKeys.authenticate(apiKey));
                }
                yield oidc.switchIfEmpty(Mono.error(GatewayExceptions.unauthorized()));
            }
            case PUBLIC -> Mono.just(ClientIdentity.anonymous());
        };
    }

    private ClientIdentity identity(Authentication authentication) {
        Set<String> scopes = scopes(authentication);
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return new ClientIdentity(jwt.getToken().getSubject(), jwt.getName(), CredentialType.JWT,
                    jwt.getToken().getId(), scopes, jwt.getToken().getExpiresAt());
        }
        if (authentication instanceof OAuth2AuthenticationToken oauth && oauth.getPrincipal() instanceof OidcUser user) {
            return new ClientIdentity(user.getSubject(), user.getName(), CredentialType.OIDC_SESSION,
                    null, scopes, user.getExpiresAt());
        }
        return new ClientIdentity(authentication.getName(), authentication.getName(), CredentialType.OIDC_SESSION,
                null, scopes, Instant.now().plusSeconds(300));
    }

    private Set<String> scopes(Authentication authentication) {
        Set<String> scopes = new HashSet<>();
        authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .filter(value -> value.startsWith("SCOPE_"))
                .map(value -> value.substring(6)).forEach(scopes::add);
        Object details = authentication.getPrincipal();
        if (details instanceof OidcUser user) {
            Object scope = user.getClaims().get("scope");
            if (scope instanceof String value) {
                scopes.addAll(Set.of(value.split("\\s+")));
            }
            Object realmAccess = user.getClaims().get("realm_access");
            if (realmAccess instanceof Map<?, ?> map && map.get("roles") instanceof Iterable<?> roles) {
                roles.forEach(role -> scopes.add(role.toString()));
            }
        }
        return Set.copyOf(scopes);
    }
}
