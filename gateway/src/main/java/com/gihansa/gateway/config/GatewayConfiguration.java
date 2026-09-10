package com.gihansa.gateway.config;

import com.gihansa.gateway.model.GatewayConfigurationSnapshot;
import com.gihansa.gateway.routing.DefaultListenerResolver;
import com.gihansa.gateway.routing.DefaultRouteResolver;
import com.gihansa.gateway.routing.ListenerResolver;
import com.gihansa.gateway.routing.RouteResolver;
import com.gihansa.gateway.routing.TargetSelector;
import com.gihansa.gateway.routing.UpstreamUriResolver;
import com.gihansa.gateway.routing.WeightedRoundRobinTargetSelector;
import com.gihansa.gateway.proxy.UpstreamClientRegistry;
import com.gihansa.gateway.reliability.TargetHealthRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class GatewayConfiguration {

    @Bean
    GatewayConfigurationCompiler gatewayConfigurationCompiler() {
        return new GatewayConfigurationCompiler();
    }

    @Bean
    GatewayConfigurationSnapshot gatewayConfigurationSnapshot(
            GatewayProperties properties, GatewayConfigurationCompiler compiler,
            @org.springframework.beans.factory.annotation.Value("${minigateway.kubernetes.enabled:false}") boolean kubernetes) {
        if (kubernetes) return new com.gihansa.gateway.kubernetes.GatewayApiCompiler().compile(
                new com.gihansa.gateway.kubernetes.GatewayApiConfiguration("", java.util.List.of(), java.util.List.of()));
        return compiler.compile(properties);
    }

    @Bean
    ConfigurationSnapshotStore configurationSnapshotStore(
            GatewayConfigurationSnapshot snapshot, UpstreamClientRegistry clients) {
        return new ConfigurationSnapshotStore(snapshot, clients);
    }

    @Bean
    ListenerResolver listenerResolver() {
        return new DefaultListenerResolver();
    }

    @Bean
    RouteResolver routeResolver() {
        return new DefaultRouteResolver();
    }

    @Bean
    TargetSelector targetSelector(TargetHealthRegistry health) {
        return new WeightedRoundRobinTargetSelector(health);
    }

    @Bean
    UpstreamUriResolver upstreamUriResolver() {
        return new UpstreamUriResolver();
    }
}
