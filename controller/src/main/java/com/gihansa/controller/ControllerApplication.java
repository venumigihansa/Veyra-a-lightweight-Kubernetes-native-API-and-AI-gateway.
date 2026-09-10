package com.gihansa.controller;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import com.gihansa.kubernetes.Resources;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import tools.jackson.databind.ObjectMapper;

@SpringBootApplication
@EnableConfigurationProperties(ControllerProperties.class)
public class ControllerApplication {
    public static void main(String[] args) { SpringApplication.run(ControllerApplication.class, args); }
    @Bean(destroyMethod = "close") KubernetesClient kubernetesClient() { return new KubernetesClientBuilder().build(); }
    @Bean Resources resources(KubernetesClient client, ObjectMapper json) { return new Resources(client, json); }
}
