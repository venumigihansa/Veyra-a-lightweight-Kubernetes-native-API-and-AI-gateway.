package com.gihansa.controlplane.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.gihansa.controlplane.config.ControlPlaneSecurityProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcReactiveOAuth2UserService;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.userinfo.ReactiveOAuth2UserService;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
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

@Configuration
@EnableRedisWebSession
@ConditionalOnProperty(name = "control-plane.security.enabled", havingValue = "true", matchIfMissing = true)
public class ControlPlaneSecurityConfiguration {
    @Bean
    NimbusReactiveJwtDecoder controlPlaneJwtDecoder(ControlPlaneSecurityProperties properties) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder
                .withIssuerLocation(properties.issuerUri().toString()).build();
        OAuth2TokenValidator<Jwt> issuer = JwtValidators
                .createDefaultWithIssuer(properties.issuerUri().toString());
        JwtTimestampValidator timestamps = new JwtTimestampValidator(properties.clockSkew());
        OAuth2TokenValidator<Jwt> audience = token -> token.getAudience().contains(properties.audience())
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new org.springframework.security.oauth2.core.OAuth2Error(
                        "invalid_token", "Required audience is missing", null));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(issuer, timestamps, audience));
        return decoder;
    }

    @Bean
    SecurityWebFilterChain controlPlaneSecurityWebFilterChain(ServerHttpSecurity http,
                                                               NimbusReactiveJwtDecoder decoder,
                                                               ControlPlaneSecurityProperties properties,
                                                               ControlPlaneErrorHandler errors) {
        CookieServerCsrfTokenRepository csrf = CookieServerCsrfTokenRepository.withHttpOnlyFalse();
        csrf.setCookieName("XSRF-TOKEN");
        csrf.setHeaderName("X-XSRF-TOKEN");
        return http
                .csrf(value -> value.csrfTokenRepository(csrf)
                        .requireCsrfProtectionMatcher(sessionCsrfMatcher(properties.sessionCookieName())))
                .authorizeExchange(authorize -> authorize
                        .pathMatchers("/actuator/health/readiness", "/actuator/health/liveness").permitAll()
                        .pathMatchers("/oauth2/**", "/login/**", "/auth/csrf", "/internal/v1/snapshots/**").permitAll()
                        .pathMatchers("/auth/me").authenticated()
                        .pathMatchers("/internal/admin/**", "/api/v1/configuration/**", "/api/v1/kubernetes/**")
                            .hasAuthority("SCOPE_gateway.admin")
                        .anyExchange().denyAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((exchange, failure) -> errors.unauthorized(exchange))
                        .accessDeniedHandler((exchange, failure) -> errors.forbidden(exchange)))
                .oauth2Login(oauth -> oauth.authenticationSuccessHandler(
                        new org.springframework.security.web.server.authentication.RedirectServerAuthenticationSuccessHandler("/admin/")))
                .oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt
                        .jwtDecoder(decoder).jwtAuthenticationConverter(jwtAuthenticationConverter())))
                .logout(logout -> logout.logoutUrl("/auth/logout"))
                .build();
    }

    @Bean
    ReactiveOAuth2UserService<OidcUserRequest, OidcUser> oidcUserService() {
        OidcReactiveOAuth2UserService delegate = new OidcReactiveOAuth2UserService();
        return request -> delegate.loadUser(request).map(user -> new DefaultOidcUser(
                mapOidcAuthorities(user.getAuthorities()), user.getIdToken(), user.getUserInfo()));
    }

    @Bean
    WebSessionIdResolver webSessionIdResolver(ControlPlaneSecurityProperties properties) {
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
            boolean unsafe = !Set.of("GET", "HEAD", "OPTIONS", "TRACE")
                    .contains(exchange.getRequest().getMethod().name());
            boolean session = exchange.getRequest().getCookies().containsKey(cookieName);
            return unsafe && session ? ServerWebExchangeMatcher.MatchResult.match()
                    : ServerWebExchangeMatcher.MatchResult.notMatch();
        };
    }
}
