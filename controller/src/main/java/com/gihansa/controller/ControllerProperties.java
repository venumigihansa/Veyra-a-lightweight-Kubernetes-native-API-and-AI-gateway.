package com.gihansa.controller;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("minigateway.controller")
public record ControllerProperties(String namespace, String identity, String image, String snapshotSecret,
                                   String url, String trustSecret, String runtimeSecret, int replicas,
                                   java.util.List<String> backendCidrs) {
    public ControllerProperties {
        namespace = namespace == null ? "minigateway" : namespace;
        identity = identity == null ? java.util.UUID.randomUUID().toString() : identity;
        image = image == null ? "minigateway:dev" : image;
        url = url == null ? "https://minigateway-controller." + namespace + ".svc:9443" : url;
        trustSecret = trustSecret == null ? "minigateway-controller-tls" : trustSecret;
        runtimeSecret = runtimeSecret == null ? "gateway-runtime-secrets" : runtimeSecret;
        replicas = replicas < 1 ? 2 : replicas;
        backendCidrs = backendCidrs == null ? java.util.List.of("10.0.0.0/8") : java.util.List.copyOf(backendCidrs);
        if (snapshotSecret == null || snapshotSecret.length() < 32)
            throw new IllegalArgumentException("Controller snapshot signing secret must have at least 32 characters");
    }
}
