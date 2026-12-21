package com.tomato.common.events;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record OrderRealtimeEvent(
        UUID orderId,
        Long seq,
        String eventType,
        Map<String, Object> payload,
        Instant timestamp
) {
}

