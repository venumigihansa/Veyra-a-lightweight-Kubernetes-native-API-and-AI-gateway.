package com.gihansa.gateway.config;

import com.gihansa.gateway.proxy.UpstreamClientRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ProxyConfiguration {

    @Bean(destroyMethod = "close")
    UpstreamClientRegistry upstreamClientRegistry() {
        return new UpstreamClientRegistry();
    }
}
