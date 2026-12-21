package com.tomato.tracking;

import com.tomato.common.events.OrderRealtimeEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class OrderTrackingRegistry {

    private static final Logger log = LoggerFactory.getLogger(OrderTrackingRegistry.class);
    private static final long DEFAULT_TIMEOUT_MS = 30 * 60 * 1000L; // 30 min

    private final ConcurrentHashMap<UUID, CopyOnWriteArrayList<SseEmitter>> emittersByOrder = new ConcurrentHashMap<>();

    public SseEmitter register(UUID orderId) {
        SseEmitter emitter = new SseEmitter(DEFAULT_TIMEOUT_MS);
        emittersByOrder.computeIfAbsent(orderId, k -> new CopyOnWriteArrayList<>()).add(emitter);

        Runnable cleanup = () -> remove(orderId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(ex -> cleanup.run());
        return emitter;
    }

    public void broadcast(OrderRealtimeEvent event) {
        List<SseEmitter> emitters = emittersByOrder.get(event.orderId());
        if (emitters == null || emitters.isEmpty()) {
            return;
        }

        boolean terminal = "delivery_completed".equals(event.eventType())
                || ("order_status".equals(event.eventType())
                && "CANCELLED".equals(String.valueOf(event.payload().get("status"))));

        for (SseEmitter emitter : emitters) {
            try {
                SseEmitter.SseEventBuilder builder = SseEmitter.event()
                        .name(event.eventType())
                        .data(event.payload());
                if (event.seq() != null) {
                    builder.id(String.valueOf(event.seq()));
                }
                emitter.send(builder);
                if (terminal) {
                    emitter.complete();
                    remove(event.orderId(), emitter);
                }
            } catch (IOException | IllegalStateException ex) {
                log.debug("Removing disconnected SSE emitter for order {}", event.orderId());
                remove(event.orderId(), emitter);
            }
        }
    }

    public int activeConnections() {
        return emittersByOrder.values().stream().mapToInt(List::size).sum();
    }

    private void remove(UUID orderId, SseEmitter emitter) {
        emittersByOrder.computeIfPresent(orderId, (id, list) -> {
            list.remove(emitter);
            return list.isEmpty() ? null : list;
        });
    }
}

