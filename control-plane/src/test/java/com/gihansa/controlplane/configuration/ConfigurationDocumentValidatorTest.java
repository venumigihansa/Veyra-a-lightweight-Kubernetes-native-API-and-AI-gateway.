package com.gihansa.controlplane.configuration;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.ObjectMapper;

class ConfigurationDocumentValidatorTest {
    private final ObjectMapper json = new ObjectMapper();
    private final ConfigurationDocumentValidator validator = new ConfigurationDocumentValidator();

    @Test void acceptsAConnectedConfigurationGraph() {
        var document = json.readTree("""
                {"listeners":[{"id":"public"}],"services":[{"id":"orders","upstreamId":"orders"}],
                 "upstreams":[{"id":"orders"}],
                 "targets":[{"id":"orders-1","upstreamId":"orders","baseUri":"http://orders:8080","enabled":true}],
                 "routes":[{"id":"orders-route","serviceId":"orders","listenerIds":["public"]}],
                 "authenticationPolicies":[],"trafficPolicies":[],"policyBindings":[]}
                """);
        assertThat(validator.validate(document)).isEmpty();
    }

    @Test void rejectsMissingReferencesAndUnusableUpstreams() {
        var document = json.readTree("""
                {"listeners":[],"services":[{"id":"orders","upstreamId":"missing"}],
                 "upstreams":[{"id":"orders"}],"targets":[],
                 "routes":[],"authenticationPolicies":[],"trafficPolicies":[],"policyBindings":[]}
                """);
        assertThat(validator.validate(document)).contains(
                "service orders references missing upstream missing", "upstream orders has no enabled target");
    }

    @Test void productionBootstrapDocumentIsValid() throws Exception {
        var document = json.readTree(new ClassPathResource("default-gateway-configuration.json").getInputStream());
        assertThat(validator.validate(document)).isEmpty();
    }
}
