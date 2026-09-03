package com.gihansa.gateway;

import com.gihansa.gateway.config.GatewayProperties;
import com.gihansa.gateway.config.GatewaySecurityProperties;
import com.gihansa.gateway.config.GatewayControlPlaneProperties;
import com.gihansa.gateway.config.GatewayLlmProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({GatewayProperties.class, GatewaySecurityProperties.class,
        GatewayControlPlaneProperties.class, GatewayLlmProperties.class})
public class GatewayApplication {
    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
