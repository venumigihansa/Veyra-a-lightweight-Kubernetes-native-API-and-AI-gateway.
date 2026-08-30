package com.gihansa.gateway.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.gihansa.gateway.model.GatewayProtocol;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

class RequestClassifierTest {
    private final RequestClassifier classifier = new RequestClassifier();

    @Test
    void recognizesACompleteWebSocketUpgrade() {
        var request = MockServerHttpRequest.get("/ws/notifications?channel=orders")
                .header("Connection", "keep-alive, Upgrade")
                .header("Upgrade", "websocket")
                .header("Sec-WebSocket-Key", "dGhlIHNhbXBsZSBub25jZQ==")
                .build();

        var context = classifier.classify(MockServerWebExchange.from(request));

        assertThat(context.protocol()).isEqualTo(GatewayProtocol.WEBSOCKET);
        assertThat(context.rawQuery()).isEqualTo("channel=orders");
    }

    @Test
    void treatsAnIncompleteUpgradeAsHttp() {
        var request = MockServerHttpRequest.get("/ws/notifications")
                .header("Upgrade", "websocket")
                .build();

        assertThat(classifier.classify(MockServerWebExchange.from(request)).protocol())
                .isEqualTo(GatewayProtocol.HTTP);
    }
}
