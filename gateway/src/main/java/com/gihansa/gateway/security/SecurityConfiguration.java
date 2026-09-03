package com.gihansa.gateway.security;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import com.gihansa.gateway.config.GatewaySecurityProperties;
import com.gihansa.gateway.error.GatewayErrorHandler;
import com.gihansa.gateway.error.GatewayExceptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcReactiveOAuth2UserService;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.userinfo.ReactiveOAuth2UserService;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.csrf.CookieServerCsrfTokenRepository;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.session.data.redis.config.annotation.web.server.EnableRedisWebSession;
import org.springframework.web.server.session.CookieWebSessionIdResolver;
import org.springframework.web.server.session.WebSessionIdResolver;
import reactor.core.publisher.Mono;

@Configuration
@ConditionalOnProperty(name = "gateway.security.enabled", havingValue = "true")
@EnableRedisWebSession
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
                                                          GatewaySecurityProperties properties,
                                                          GatewayErrorHandler errors) {
        CookieServerCsrfTokenRepository csrf = CookieServerCsrfTokenRepository.withHttpOnlyFalse();
        csrf.setCookieName("XSRF-TOKEN");
        csrf.setHeaderName("X-XSRF-TOKEN");
        return http
                .csrf(value -> value.csrfTokenRepository(csrf)
                        .requireCsrfProtectionMatcher(sessionCsrfMatcher(properties.sessionCookieName())))
                .authorizeExchange(authorize -> authorize
                        .pathMatchers("/oauth2/**", "/login/**", "/auth/csrf").permitAll()
                        .pathMatchers(HttpMethod.GET, "/auth/me").authenticated()
                        .pathMatchers("/internal/admin/**").hasAuthority("SCOPE_gateway.admin")
                        .anyExchange().permitAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((exchange, failure) -> errors.write(exchange,
                                GatewayExceptions.unauthorized(), requestId(exchange)))
                        .accessDeniedHandler((exchange, failure) -> errors.write(exchange,
                                GatewayExceptions.forbidden(), requestId(exchange))))
                .oauth2Login(oauth -> {})
                .oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt
                        .jwtDecoder(decoder).jwtAuthenticationConverter(jwtAuthenticationConverter())))
                .logout(logout -> logout.logoutUrl("/auth/logout"))
                .build();
    }

    private String requestId(org.springframework.web.server.ServerWebExchange exchange) {
        String value = exchange.getRequest().getHeaders().getFirst("X-Request-Id");
        return value == null ? java.util.UUID.randomUUID().toString() : value;
    }

    @Bean
    ReactiveOAuth2UserService<OidcUserRequest, OidcUser> oidcUserService() {
        OidcReactiveOAuth2UserService delegate = new OidcReactiveOAuth2UserService();
        return request -> delegate.loadUser(request).map(user -> new DefaultOidcUser(
                mapOidcAuthorities(user.getAuthorities()), user.getIdToken(), user.getUserInfo()));
    }

    @Bean
    WebSessionIdResolver webSessionIdResolver(GatewaySecurityProperties properties) {
        CookieWebSessionIdResolver resolver = new CookieWebSessionIdResolver();
        resolver.setCookieName(properties.sessionCookieName());
        resolver.addCookieInitializer(builder -> builder.httpOnly(true).secure(properties.sessionCookieSecure())
                .sameSite("Lax").path("/"));
        return resolver;
    }

    private ReactiveJwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();
        ReactiveJwtAuthenticationConverter converter = new ReactiveJwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Collection<GrantedAuthority> values = new ArrayList<>(scopes.convert(jwt));
            addRealmRoles(values, jwt.getClaim("realm_access"));
            return reactor.core.publisher.Flux.fromIterable(values);
        });
        return converter;
    }

    private Collection<? extends GrantedAuthority> mapOidcAuthorities(Collection<? extends GrantedAuthority> input) {
        List<GrantedAuthority> output = new ArrayList<>(input);
        input.stream().filter(OidcUserAuthority.class::isInstance).map(OidcUserAuthority.class::cast)
                .forEach(authority -> {
                    Object scope = authority.getAttributes().get("scope");
                    if (scope instanceof String value) {
                        for (String item : value.split("\\s+")) {
                            output.add(new SimpleGrantedAuthority("SCOPE_" + item));
                        }
                    }
                    addRealmRoles(output, authority.getAttributes().get("realm_access"));
                });
        return List.copyOf(output);
    }

    private static void addRealmRoles(Collection<GrantedAuthority> target, Object realmAccess) {
        if (realmAccess instanceof Map<?, ?> map && map.get("roles") instanceof Iterable<?> roles) {
            roles.forEach(role -> target.add(new SimpleGrantedAuthority("SCOPE_" + role)));
        }
    }

    private ServerWebExchangeMatcher sessionCsrfMatcher(String cookieName) {
        return exchange -> {
            boolean unsafe = !SetHolder.SAFE_METHODS.contains(exchange.getRequest().getMethod());
            boolean session = exchange.getRequest().getCookies().containsKey(cookieName);
            return unsafe && session ? ServerWebExchangeMatcher.MatchResult.match()
                    : ServerWebExchangeMatcher.MatchResult.notMatch();
        };
    }

    private static final class SetHolder {
        private static final java.util.Set<HttpMethod> SAFE_METHODS = java.util.Set.of(
                HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS, HttpMethod.TRACE);
    }
}
