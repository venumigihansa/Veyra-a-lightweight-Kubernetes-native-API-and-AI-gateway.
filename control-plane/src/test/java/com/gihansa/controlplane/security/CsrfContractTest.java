package com.gihansa.controlplane.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.web.server.csrf.*;
import org.springframework.http.HttpCookie;
import reactor.core.publisher.Mono;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;

class CsrfContractTest {
    @Test void issuedMaskedTokenWorksForUiWritesAndMissingTokenIsForbidden() {
        var filter=new CsrfWebFilter();
        var repository=CookieServerCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookieName("XSRF-TOKEN");repository.setHeaderName("X-XSRF-TOKEN");
        filter.setCsrfTokenRepository(repository);
        var initial=MockServerWebExchange.from(MockServerHttpRequest.get("/auth/csrf"));
        var token=new AtomicReference<CsrfToken>();
        filter.filter(initial, exchange -> new AuthController().csrf(exchange).doOnNext(response -> token.set(response.getBody())).then()).block();
        assertThat(token.get()).isNotNull();
        var cookie=initial.getResponse().getCookies().getFirst("XSRF-TOKEN");
        assertThat(cookie).isNotNull();
        var request=MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/kubernetes/namespaces/apps/httproutes")
                .cookie(new HttpCookie("XSRF-TOKEN",cookie.getValue())).header("X-XSRF-TOKEN",token.get().getToken()));
        filter.filter(request,exchange -> exchange.getResponse().setComplete()).block();
        assertThat(request.getResponse().getStatusCode()).isNull(); // no rejection status was written
        var denied=MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/kubernetes/namespaces/apps/httproutes")
                .cookie(new HttpCookie("XSRF-TOKEN",cookie.getValue())));
        filter.filter(denied,exchange -> Mono.error(new AssertionError("Missing CSRF token reached handler"))).block();
        assertThat(denied.getResponse().getStatusCode().value()).isEqualTo(403);
    }
}
