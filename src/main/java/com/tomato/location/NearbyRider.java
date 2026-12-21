package com.tomato.location;

import java.util.UUID;

public record NearbyRider(
        UUID riderId,
        double distanceKm,
        double latitude,
        double longitude
) {
}

