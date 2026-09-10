package com.gihansa.gateway.security;

import java.util.HashSet;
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
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public final class CompositeAuthenticator implements Authenticator {
    private final ApiKeyService apiKeys;
    private final GatewaySecurityProperties properties;
    private final org.springframework.security.oauth2.jwt.ReactiveJwtDecoder decoder;

    public CompositeAuthenticator(ApiKeyService apiKeys, GatewaySecurityProperties properties) {
        this(apiKeys, properties, null);
    }
    @org.springframework.beans.factory.annotation.Autowired
    public CompositeAuthenticator(ApiKeyService apiKeys, GatewaySecurityProperties properties,
                                  org.springframework.security.oauth2.jwt.ReactiveJwtDecoder decoder) {
        this.apiKeys = apiKeys;
        this.properties = properties;
        this.decoder = decoder;
    }

    @Override
    public Mono<ClientIdentity> authenticate(ServerWebExchange exchange, AuthenticationPolicy policy) {
        if (policy.mode() == AuthenticationMode.PUBLIC) {
            return Mono.just(ClientIdentity.anonymous());
        }
        String apiKey = exchange.getRequest().getHeaders().getFirst(properties.apiKeyHeader());
        String bearer = exchange.getRequest().getHeaders().getFirst("Authorization");
        Mono<ClientIdentity> jwt = decoder != null && bearer != null && bearer.startsWith("Bearer ")
                ? decoder.decode(bearer.substring(7)).flatMap(SecurityConfiguration.jwtAuthenticationConverter()::convert)
                    .map(this::identity).onErrorMap(org.springframework.security.oauth2.jwt.JwtException.class, error -> GatewayExceptions.unauthorized())
                : exchange.getPrincipal()
                .ofType(JwtAuthenticationToken.class)
                .filter(Authentication::isAuthenticated)
                .map(this::identity);

        return switch (policy.mode()) {
            case API_KEY -> apiKey == null ? Mono.error(GatewayExceptions.unauthorized()) : apiKeys.authenticate(apiKey);
            case JWT -> jwt.switchIfEmpty(Mono.error(GatewayExceptions.unauthorized()));
            case API_KEY_OR_JWT -> {
                if (apiKey != null) {
                    yield jwt.hasElement().flatMap(hasJwt -> hasJwt
                            ? Mono.error(GatewayExceptions.unauthorized()) : apiKeys.authenticate(apiKey));
                }
                yield jwt.switchIfEmpty(Mono.error(GatewayExceptions.unauthorized()));
            }
            case PUBLIC -> Mono.just(ClientIdentity.anonymous());
        };
    }

    private ClientIdentity identity(Authentication authentication) {
        Set<String> scopes = scopes(authentication);
        JwtAuthenticationToken jwt = (JwtAuthenticationToken) authentication;
        return new ClientIdentity(jwt.getToken().getSubject(), jwt.getName(), CredentialType.JWT,
                jwt.getToken().getId(), scopes, jwt.getToken().getExpiresAt());
    }

    private Set<String> scopes(Authentication authentication) {
        Set<String> scopes = new HashSet<>();
        authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .filter(value -> value.startsWith("SCOPE_"))
                .map(value -> value.substring(6)).forEach(scopes::add);
        return Set.copyOf(scopes);
    }
}
