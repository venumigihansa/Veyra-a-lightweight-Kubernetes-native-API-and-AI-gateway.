package com.gihansa.gateway.config;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("gateway.llm")
public record GatewayLlmProperties(boolean enabled, String serviceId, String apiKey,
                                   long maxPromptBytes, long defaultMaxCompletionTokens,
                                   long tokenCapacity, long tokenRefillPerMinute,
                                   Map<String, Model> models) {
    public GatewayLlmProperties {
        serviceId = serviceId == null ? "openai" : serviceId;
        apiKey = apiKey == null ? "" : apiKey;
        maxPromptBytes = maxPromptBytes <= 0 ? 1_048_576 : maxPromptBytes;
        defaultMaxCompletionTokens = defaultMaxCompletionTokens <= 0 ? 1024 : defaultMaxCompletionTokens;
        tokenCapacity = tokenCapacity <= 0 ? 100_000 : tokenCapacity;
        tokenRefillPerMinute = tokenRefillPerMinute <= 0 ? 10_000 : tokenRefillPerMinute;
        models = models == null ? Map.of() : Map.copyOf(models);
    }
    public record Model(String providerModel, double inputPricePerMillion, double outputPricePerMillion) {}
}
