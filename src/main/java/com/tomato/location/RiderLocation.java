package com.tomato.location;

import java.time.Instant;

public record RiderLocation(
        double latitude,
        double longitude,
        Double heading,
        Double speed,
        Instant updatedAt
) {
}

