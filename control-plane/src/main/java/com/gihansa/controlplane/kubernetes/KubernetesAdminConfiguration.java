package com.gihansa.controlplane.kubernetes;

import com.gihansa.kubernetes.Resources;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Configuration
@ConditionalOnProperty(name="minigateway.kubernetes.enabled", havingValue="true")
public class KubernetesAdminConfiguration {
    @Bean(destroyMethod="close") KubernetesClient adminKubernetesClient() { return new KubernetesClientBuilder().build(); }
    @Bean Resources adminResources(KubernetesClient client, ObjectMapper json) { return new Resources(client, json); }
    @Bean org.springframework.web.server.WebFilter legacyRouteWriteGuard() {
        return (exchange, chain) -> {
            String path = exchange.getRequest().getPath().value();
            if (path.startsWith("/internal/v1/snapshots/") || path.startsWith("/api/v1/configuration/")
                    && !java.util.Set.of("GET", "HEAD", "OPTIONS").contains(exchange.getRequest().getMethod().name())) {
                exchange.getResponse().setStatusCode(org.springframework.http.HttpStatus.GONE);
                return exchange.getResponse().setComplete();
            }
            return chain.filter(exchange);
        };
    }
}
