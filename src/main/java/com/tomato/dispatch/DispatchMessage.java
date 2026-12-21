package com.tomato.dispatch;

import java.time.Instant;
import java.util.UUID;

public record DispatchMessage(
        UUID messageId,
        UUID orderId,
        String eventType,
        Instant triggeredAt
) {
}

