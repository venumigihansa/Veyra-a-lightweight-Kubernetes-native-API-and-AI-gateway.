package com.gihansa.gateway.reliability;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

@Component
public final class GatewayDrainManager {
    private final AtomicBoolean draining = new AtomicBoolean();
    private final LongAdder activeRequests = new LongAdder();
    private final Sinks.Empty<Void> drainSignal = Sinks.empty();

    public boolean acceptingTraffic() { return !draining.get(); }
    public void requestStarted() { activeRequests.increment(); }
    public void requestFinished() { activeRequests.decrement(); }
    public long activeRequests() { return activeRequests.sum(); }
    public Mono<Void> whenDraining() { return drainSignal.asMono(); }

    @EventListener(ContextClosedEvent.class)
    void beginDrain() { draining.set(true); drainSignal.tryEmitEmpty(); }
}
