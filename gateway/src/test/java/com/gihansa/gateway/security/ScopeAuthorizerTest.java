package com.gihansa.gateway.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import com.gihansa.gateway.model.AuthenticationMode;
import com.gihansa.gateway.model.AuthenticationPolicy;
import com.gihansa.gateway.model.ClientIdentity;
import com.gihansa.gateway.model.CredentialType;
import org.junit.jupiter.api.Test;

class ScopeAuthorizerTest {
    private final ScopeAuthorizer authorizer = new ScopeAuthorizer();

    @Test
    void requiresEveryConfiguredScope() {
        var identity = new ClientIdentity("client", "subject", CredentialType.API_KEY, "key",
                Set.of("orders.read"), null);
        var policy = new AuthenticationPolicy(AuthenticationMode.API_KEY,
                Set.of("orders.read", "orders.write"));

        var decision = authorizer.authorize(identity, policy).block();

        assertThat(decision).isNotNull();
        assertThat(decision.allowed()).isFalse();
        assertThat(decision.missingScopes()).containsExactly("orders.write");
    }

    @Test
    void allowsIdentityWithAllScopes() {
        var identity = new ClientIdentity("client", "subject", CredentialType.JWT, null,
                Set.of("orders.read", "orders.write"), null);
        var policy = new AuthenticationPolicy(AuthenticationMode.JWT, Set.of("orders.write"));

        assertThat(authorizer.authorize(identity, policy).block().allowed()).isTrue();
    }
}
