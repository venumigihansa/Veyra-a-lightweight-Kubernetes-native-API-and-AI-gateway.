package com.gihansa.controlplane.configuration;

import java.io.IOException;
import com.gihansa.controlplane.configuration.ConfigurationModels.CreateDraftRequest;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="minigateway.kubernetes.enabled", havingValue="false", matchIfMissing=true)
public final class ConfigurationBootstrap implements ApplicationRunner {
    private final ConfigurationVersionService configurations;
    private final ObjectMapper json;

    public ConfigurationBootstrap(ConfigurationVersionService configurations, ObjectMapper json) {
        this.configurations = configurations; this.json = json;
    }

    @Override public void run(ApplicationArguments args) throws IOException {
        JsonNode defaults = json.readTree(new ClassPathResource("default-gateway-configuration.json").getInputStream());
        configurations.active().switchIfEmpty(Mono.defer(() -> configurations
                .create(new CreateDraftRequest(null, defaults), "system-bootstrap")
                .flatMap(draft -> configurations.publish(draft.id())))).block();
    }
}
