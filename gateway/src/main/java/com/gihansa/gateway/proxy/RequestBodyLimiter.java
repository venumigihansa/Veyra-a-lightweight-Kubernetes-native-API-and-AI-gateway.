package com.gihansa.gateway.proxy;

import java.util.concurrent.atomic.AtomicLong;

import com.gihansa.gateway.error.GatewayExceptions;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;

import reactor.core.publisher.Flux;

final class RequestBodyLimiter {
    private RequestBodyLimiter() {
    }

    static Flux<DataBuffer> limit(Flux<DataBuffer> body, long maximumBytes) {
        AtomicLong observed = new AtomicLong();
        return body.handle((buffer, sink) -> {
            if (observed.addAndGet(buffer.readableByteCount()) > maximumBytes) {
                DataBufferUtils.release(buffer);
                sink.error(GatewayExceptions.requestTooLarge(maximumBytes));
                return;
            }
            sink.next(buffer);
        });
    }
}
