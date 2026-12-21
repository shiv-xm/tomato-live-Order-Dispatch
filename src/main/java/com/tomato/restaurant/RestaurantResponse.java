package com.tomato.restaurant;

import java.util.UUID;

public record RestaurantResponse(
        UUID id,
        String name,
        String address,
        double latitude,
        double longitude,
        boolean active
) {
    public static RestaurantResponse from(Restaurant r) {
        return new RestaurantResponse(
                r.getId(),
                r.getName(),
                r.getAddress(),
                r.getLatitude(),
                r.getLongitude(),
                r.isActive()
        );
    }
}

