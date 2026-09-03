package com.gihansa.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.reactive.context.ReactiveWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import io.netty.util.ReferenceCountUtil;

class GatewayIntegrationTest {
    private static DisposableServer backend;
    private static ConfigurableApplicationContext gatewayContext;
    private static int gatewayPort;

    @BeforeAll
    static void startServers() {
        backend = HttpServer.create().port(0).route(routes -> routes
                .get("/orders/{id}", (request, response) -> {
                    String id = request.param("id");
                    if ("slow".equals(id)) {
                        return response.sendString(Mono.delay(Duration.ofMillis(300)).thenReturn("slow"));
                    }
                    return response.status(201)
                            .header("Content-Type", "text/plain")
                            .header("X-Service-Version", "test")
                            .sendString(Mono.just(id + "|" + request.uri() + "|"
                                    + request.requestHeaders().get("X-Test-Header") + "|"
                                    + request.requestHeaders().get("X-Request-Id")));
                })
                .post("/orders", (request, response) -> response.status(202)
                        .header("Content-Type", "text/plain")
                        .send(request.receive().retain()))
                .ws("/ws/echo", (inbound, outbound) -> outbound.sendObject(
                        inbound.receiveFrames().map(ReferenceCountUtil::retain))))
                .bindNow();

        String backendPort = Integer.toString(backend.port());
        gatewayContext = new SpringApplicationBuilder(GatewayApplication.class).run(
                "--spring.config.location=optional:classpath:/gateway-test-none.yml",
                "--server.port=0",
                "--spring.r2dbc.url=r2dbc:postgresql://localhost:5432/gateway",
                "--spring.r2dbc.username=gateway",
                "--spring.r2dbc.password=gateway-disabled",
                "--gateway.listeners[0].id=public",
                "--gateway.listeners[0].bind-address=0.0.0.0",
                "--gateway.listeners[0].port=0",
                "--gateway.listeners[0].protocols[0]=HTTP",
                "--gateway.listeners[0].protocols[1]=WEBSOCKET",
                "--gateway.listeners[0].hostnames[0]=*",
                "--gateway.listeners[0].tls-mode=DISABLED",
                "--gateway.services[0].id=orders",
                "--gateway.services[0].upstream-id=orders",
                "--gateway.services[0].connect-timeout=1s",
                "--gateway.services[0].response-timeout=100ms",
                "--gateway.services[1].id=socket",
                "--gateway.services[1].upstream-id=socket",
                "--gateway.services[1].connect-timeout=1s",
                "--gateway.services[1].response-timeout=2s",
                "--gateway.services[2].id=unavailable",
                "--gateway.services[2].upstream-id=unavailable",
                "--gateway.services[2].connect-timeout=100ms",
                "--gateway.services[2].response-timeout=1s",
                "--gateway.upstreams[0].id=orders",
                "--gateway.upstreams[0].algorithm=WEIGHTED_ROUND_ROBIN",
                "--gateway.upstreams[1].id=socket",
                "--gateway.upstreams[1].algorithm=WEIGHTED_ROUND_ROBIN",
                "--gateway.upstreams[2].id=unavailable",
                "--gateway.upstreams[2].algorithm=WEIGHTED_ROUND_ROBIN",
                "--gateway.targets[0].id=orders-1",
                "--gateway.targets[0].upstream-id=orders",
                "--gateway.targets[0].base-uri=http://localhost:" + backendPort + "/orders",
                "--gateway.targets[0].weight=100",
                "--gateway.targets[0].enabled=true",
                "--gateway.targets[1].id=socket-1",
                "--gateway.targets[1].upstream-id=socket",
                "--gateway.targets[1].base-uri=ws://localhost:" + backendPort + "/ws/echo",
                "--gateway.targets[1].weight=100",
                "--gateway.targets[1].enabled=true",
                "--gateway.targets[2].id=unavailable-1",
                "--gateway.targets[2].upstream-id=unavailable",
                "--gateway.targets[2].base-uri=http://127.0.0.1:1/unavailable",
                "--gateway.targets[2].weight=100",
                "--gateway.targets[2].enabled=true",
                "--gateway.routes[0].id=orders",
                "--gateway.routes[0].listener-ids[0]=public",
                "--gateway.routes[0].service-id=orders",
                "--gateway.routes[0].protocol=HTTP",
                "--gateway.routes[0].path-prefix=/api/orders",
                "--gateway.routes[0].methods[0]=GET",
                "--gateway.routes[0].methods[1]=POST",
                "--gateway.routes[0].strip-prefix=true",
                "--gateway.routes[0].priority=100",
                "--gateway.routes[0].max-request-bytes=8",
                "--gateway.routes[0].request-headers[0]=content-type",
                "--gateway.routes[0].request-headers[1]=x-test-header",
                "--gateway.routes[0].request-headers[2]=x-request-id",
                "--gateway.routes[0].response-headers[0]=content-type",
                "--gateway.routes[0].response-headers[1]=x-service-version",
                "--gateway.routes[1].id=socket",
                "--gateway.routes[1].listener-ids[0]=public",
                "--gateway.routes[1].service-id=socket",
                "--gateway.routes[1].protocol=WEBSOCKET",
                "--gateway.routes[1].path-prefix=/ws/notifications",
                "--gateway.routes[1].strip-prefix=true",
                "--gateway.routes[1].priority=100",
                "--gateway.routes[1].max-request-bytes=65536",
                "--gateway.routes[2].id=unavailable",
                "--gateway.routes[2].listener-ids[0]=public",
                "--gateway.routes[2].service-id=unavailable",
                "--gateway.routes[2].protocol=HTTP",
                "--gateway.routes[2].path-prefix=/api/unavailable",
                "--gateway.routes[2].methods[0]=GET",
                "--gateway.routes[2].strip-prefix=true",
                "--gateway.routes[2].priority=100",
                "--gateway.routes[2].max-request-bytes=1024");
        gatewayPort = ((ReactiveWebServerApplicationContext) gatewayContext).getWebServer().getPort();
    }

    @AfterAll
    static void stopServers() {
        if (gatewayContext != null) {
            gatewayContext.close();
        }
        if (backend != null) {
            backend.disposeNow();
        }
    }

    @Test
    void proxiesStatusQueryAndAllowedHeaders() {
        WebClient client = WebClient.create("http://localhost:" + gatewayPort);

        var response = client.get().uri(URI.create(
                        "http://localhost:" + gatewayPort + "/api/orders/42?expand=a%2Fb"))
                .header("X-Test-Header", "forwarded")
                .exchangeToMono(value -> value.bodyToMono(String.class)
                        .map(body -> new Object[]{value.statusCode().value(),
                                value.headers().header("X-Service-Version"), body}))
                .block(Duration.ofSeconds(3));

        assertThat(response).isNotNull();
        assertThat(response[0]).isEqualTo(201);
        assertThat(response[1]).isEqualTo(List.of("test"));
        assertThat((String) response[2]).contains("42|/orders/42?expand=a%2Fb|forwarded|");

        String generatedRequestId = client.get().uri("/api/orders/7")
                .retrieve().bodyToMono(String.class).block(Duration.ofSeconds(3));
        assertThat(generatedRequestId).matches("7\\|/orders/7\\|null\\|[0-9a-f-]{36}");
    }

    @Test
    void streamsPostBodyAndRejectsOversizedRequests() {
        WebClient client = WebClient.create("http://localhost:" + gatewayPort);

        String echoed = client.post().uri("/api/orders")
                .contentType(MediaType.TEXT_PLAIN)
                .bodyValue("12345678")
                .retrieve().bodyToMono(String.class).block(Duration.ofSeconds(3));
        assertThat(echoed).isEqualTo("12345678");

        var status = client.post().uri("/api/orders")
                .bodyValue("123456789")
                .exchangeToMono(response -> Mono.just(response.statusCode().value()))
                .block(Duration.ofSeconds(3));
        assertThat(status).isEqualTo(413);

        var chunkedStatus = client.post().uri("/api/orders")
                .body(Flux.just("1234", "56789"), String.class)
                .exchangeToMono(response -> Mono.just(response.statusCode().value()))
                .block(Duration.ofSeconds(3));
        assertThat(chunkedStatus).isEqualTo(413);
    }

    @Test
    void returnsStableNotFoundAndTimeoutErrors() {
        WebClient client = WebClient.create("http://localhost:" + gatewayPort);

        int notFound = client.get().uri("/missing")
                .exchangeToMono(response -> Mono.just(response.statusCode().value())).block();
        int timeout = client.get().uri("/api/orders/slow")
                .exchangeToMono(response -> Mono.just(response.statusCode().value())).block();
        int badGateway = client.get().uri("/api/unavailable")
                .exchangeToMono(response -> Mono.just(response.statusCode().value())).block();

        assertThat(notFound).isEqualTo(404);
        assertThat(timeout).isEqualTo(504);
        assertThat(badGateway).isEqualTo(502);
    }

    @Test
    void relaysWebSocketTextFrames() {
        AtomicReference<String> received = new AtomicReference<>();
        ReactorNettyWebSocketClient client = new ReactorNettyWebSocketClient();

        client.execute(URI.create("ws://localhost:" + gatewayPort + "/ws/notifications?channel=orders"),
                        session -> session.send(Mono.just(session.textMessage("hello")))
                                .thenMany(session.receive().take(1)
                                        .doOnNext(message -> received.set(message.getPayloadAsText(StandardCharsets.UTF_8))))
                                .then())
                .block(Duration.ofSeconds(3));

        assertThat(received.get()).isEqualTo("hello");
    }

    @Test
    void relaysWebSocketBinaryFrames() {
        byte[] sent = {0, 1, 2, 127, -1};
        AtomicReference<byte[]> received = new AtomicReference<>();
        ReactorNettyWebSocketClient client = new ReactorNettyWebSocketClient();

        client.execute(URI.create("ws://localhost:" + gatewayPort + "/ws/notifications"),
                        session -> session.send(Mono.just(session.binaryMessage(factory -> factory.wrap(sent))))
                                .thenMany(session.receive().take(1).doOnNext(message -> {
                                    byte[] bytes = new byte[message.getPayload().readableByteCount()];
                                    message.getPayload().read(bytes);
                                    received.set(bytes);
                                })).then())
                .block(Duration.ofSeconds(3));

        assertThat(Arrays.equals(received.get(), sent)).isTrue();
    }
}
