package com.gihansa.gateway.config;

import com.gihansa.gateway.proxy.UpstreamClientRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

@Configuration
public class ProxyConfiguration {

    @Bean(destroyMethod = "close")
    UpstreamClientRegistry upstreamClientRegistry() {
        return new UpstreamClientRegistry();
    }

    @Bean
    WebClient.Builder webClientBuilder() {
        return WebClient.builder();
    }
}
