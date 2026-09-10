package com.gihansa.gateway.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Map;

import com.gihansa.gateway.config.GatewaySecurityProperties;
import com.gihansa.gateway.error.GatewayErrorHandler;
import com.gihansa.gateway.error.GatewayExceptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;

@Configuration
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
public class SecurityConfiguration {
    @Bean
    NimbusReactiveJwtDecoder gatewayJwtDecoder(GatewaySecurityProperties properties) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withIssuerLocation(
                properties.issuerUri().toString()).build();
        OAuth2TokenValidator<Jwt> issuer = JwtValidators.createDefaultWithIssuer(properties.issuerUri().toString());
        JwtTimestampValidator timestamps = new JwtTimestampValidator(properties.clockSkew());
        OAuth2TokenValidator<Jwt> audience = token -> token.getAudience().contains(properties.audience())
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new org.springframework.security.oauth2.core.OAuth2Error(
                        "invalid_token", "Required audience is missing", null));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(issuer, timestamps, audience));
        return decoder;
    }

    @Bean
    SecurityWebFilterChain gatewaySecurityWebFilterChain(ServerHttpSecurity http,
                                                          NimbusReactiveJwtDecoder decoder,
                                                          GatewayErrorHandler errors) {
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authorizeExchange(authorize -> authorize.anyExchange().permitAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((exchange, failure) -> errors.write(exchange,
                                GatewayExceptions.unauthorized(), requestId(exchange)))
                        .accessDeniedHandler((exchange, failure) -> errors.write(exchange,
                                GatewayExceptions.forbidden(), requestId(exchange))))
                // Credentials are decoded after route resolution by CompositeAuthenticator.
                // A stray/expired Bearer header must not turn a public route into a 401.
                .build();
    }

    private String requestId(org.springframework.web.server.ServerWebExchange exchange) {
        String value = exchange.getRequest().getHeaders().getFirst("X-Request-Id");
        return value == null ? java.util.UUID.randomUUID().toString() : value;
    }

    static ReactiveJwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();
        ReactiveJwtAuthenticationConverter converter = new ReactiveJwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Collection<GrantedAuthority> values = new ArrayList<>(scopes.convert(jwt));
            addRealmRoles(values, jwt.getClaim("realm_access"));
            return reactor.core.publisher.Flux.fromIterable(values);
        });
        return converter;
    }

    private static void addRealmRoles(Collection<GrantedAuthority> target, Object realmAccess) {
        if (realmAccess instanceof Map<?, ?> map && map.get("roles") instanceof Iterable<?> roles) {
            roles.forEach(role -> target.add(new SimpleGrantedAuthority("SCOPE_" + role)));
        }
    }
}
