package com.gihansa.gateway.llm;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import com.gihansa.gateway.config.GatewayLlmProperties;
import com.gihansa.gateway.error.GatewayExceptions;
import com.gihansa.gateway.model.ProxyRequest;
import com.gihansa.gateway.model.TokenBucketPolicy;
import com.gihansa.gateway.ratelimit.RateLimitRequest;
import com.gihansa.gateway.ratelimit.RateLimiter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Component
public final class OpenAiProxyClient {
    private final GatewayLlmProperties properties;
    private final WebClient client;
    private final ObjectMapper json;
    private final RateLimiter limiter;
    private final MeterRegistry metrics;

    public OpenAiProxyClient(GatewayLlmProperties properties, WebClient.Builder client, ObjectMapper json,
                             RateLimiter limiter, MeterRegistry metrics) {
        this.properties = properties; this.client = client.build(); this.json = json;
        this.limiter = limiter; this.metrics = metrics;
    }

    public boolean supports(ProxyRequest request) {
        return properties.serviceId().equals(request.routeMatch().service().id());
    }

    public Mono<Void> proxy(ServerWebExchange exchange, ProxyRequest request) {
        if (!properties.enabled()) return Mono.error(GatewayExceptions.upstreamUnavailable());
        if (exchange.getRequest().getMethod() == HttpMethod.GET
                && exchange.getRequest().getPath().value().equals("/v1/models")) return models(exchange);
        if (properties.apiKey().isBlank()) return Mono.error(GatewayExceptions.upstreamUnavailable());
        int maximum = Math.toIntExact(Math.min(properties.maxPromptBytes(), Integer.MAX_VALUE));
        return DataBufferUtils.join(exchange.getRequest().getBody(), maximum).flatMap(buffer -> {
            byte[] input = new byte[buffer.readableByteCount()]; buffer.read(input); DataBufferUtils.release(buffer);
            JsonNode parsed = json.readTree(input);
            if (!(parsed instanceof ObjectNode body)) return Mono.error(GatewayExceptions.invalidRequest("JSON object required"));
            String alias = body.path("model").asText("");
            GatewayLlmProperties.Model model = properties.models().get(alias);
            if (model == null) return Mono.error(GatewayExceptions.invalidRequest("Unknown model alias"));
            long promptTokens = Math.max(1, input.length / 4);
            long completionTokens = body.path("max_completion_tokens").asLong(properties.defaultMaxCompletionTokens());
            long reservation = Math.addExact(promptTokens, completionTokens);
            String clientId = request.identity() == null ? "anonymous" : request.identity().clientId();
            TokenBucketPolicy quota = new TokenBucketPolicy(properties.tokenCapacity(),
                    properties.tokenRefillPerMinute(), Duration.ofMinutes(1));
            RateLimitRequest limit = new RateLimitRequest("gateway:llm:tokens:" + clientId, quota, reservation);
            body.put("model", model.providerModel());
            boolean streaming = body.path("stream").asBoolean(false);
            if (streaming) body.withObject("stream_options").put("include_usage", true);
            return limiter.evaluate(limit).flatMap(decision -> {
                if (!decision.allowed()) return Mono.error(GatewayExceptions.tooManyRequests(
                        Math.max(1, decision.retryAfter().toSeconds())));
                return send(exchange, request, body, alias, model, streaming, limit, reservation)
                        .onErrorResume(failure -> limiter.refund(limit).then(Mono.error(failure)));
            });
        }).onErrorMap(org.springframework.core.io.buffer.DataBufferLimitException.class,
                ignored -> GatewayExceptions.requestTooLarge(properties.maxPromptBytes()));
    }

    private Mono<Void> send(ServerWebExchange exchange, ProxyRequest request, ObjectNode body,
                            String alias, GatewayLlmProperties.Model model, boolean streaming,
                            RateLimitRequest reservationRequest, long reservation) {
        long started = System.nanoTime(); AtomicBoolean first = new AtomicBoolean();
        return client.post().uri(request.upstreamUri())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.apiKey())
                .contentType(MediaType.APPLICATION_JSON).accept(streaming ? MediaType.TEXT_EVENT_STREAM : MediaType.APPLICATION_JSON)
                .bodyValue(json.writeValueAsBytes(body)).exchangeToMono(response -> {
                    exchange.getResponse().setStatusCode(response.statusCode());
                    MediaType contentType = response.headers().contentType().orElse(MediaType.APPLICATION_JSON);
                    exchange.getResponse().getHeaders().setContentType(contentType);
                    if (streaming) return exchange.getResponse().writeWith(response
                            .bodyToFlux(org.springframework.core.io.buffer.DataBuffer.class).doOnNext(ignored -> {
                                if (first.compareAndSet(false, true)) metrics.timer("gateway.llm.first_token", "model", alias)
                                        .record(System.nanoTime() - started, java.util.concurrent.TimeUnit.NANOSECONDS);
                            }));
                    return response.bodyToMono(byte[].class).defaultIfEmpty(new byte[0]).flatMap(bytes -> {
                        recordUsage(bytes, alias, model);
                        long used = usageTotal(bytes);
                        Mono<Void> reconcile = used > 0 && used < reservation
                                ? limiter.refund(new RateLimitRequest(reservationRequest.key(),
                                    reservationRequest.policy(), reservation - used)) : Mono.empty();
                        return reconcile.then(exchange.getResponse().writeWith(Mono.just(
                                exchange.getResponse().bufferFactory().wrap(bytes))));
                    });
                }).doFinally(signal -> metrics.timer("gateway.llm.duration", "model", alias)
                        .record(System.nanoTime() - started, java.util.concurrent.TimeUnit.NANOSECONDS));
    }

    private void recordUsage(byte[] response, String alias, GatewayLlmProperties.Model model) {
        try {
            JsonNode usage = json.readTree(response).path("usage");
            long input = usage.path("prompt_tokens").asLong(0);
            long output = usage.path("completion_tokens").asLong(0);
            metrics.summary("gateway.llm.tokens", "model", alias, "type", "input").record(input);
            metrics.summary("gateway.llm.tokens", "model", alias, "type", "output").record(output);
            double cost = input * model.inputPricePerMillion() / 1_000_000d
                    + output * model.outputPricePerMillion() / 1_000_000d;
            metrics.summary("gateway.llm.estimated_cost", "model", alias).record(cost);
        } catch (RuntimeException ignored) {
            // Provider errors and forward-compatible response shapes may not contain usage.
        }
    }

    private long usageTotal(byte[] response) {
        try { return json.readTree(response).path("usage").path("total_tokens").asLong(0); }
        catch (RuntimeException ignored) { return 0; }
    }

    private Mono<Void> models(ServerWebExchange exchange) {
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> body = Map.of("object", "list", "data", properties.models().entrySet().stream()
                .map(entry -> Map.of("id", entry.getKey(), "object", "model")).toList());
        byte[] bytes = json.writeValueAsBytes(body);
        return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(bytes)));
    }
}
