package com.tomato.restaurant;

import com.tomato.common.exception.BadRequestException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.common.util.GeoUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/restaurants")
@Tag(name = "Restaurants", description = "Public restaurant discovery endpoints (PostGIS backed)")
public class RestaurantController {

    private final RestaurantRepository restaurantRepository;

    public RestaurantController(RestaurantRepository restaurantRepository) {
        this.restaurantRepository = restaurantRepository;
    }

    @GetMapping
    @Operation(summary = "List active restaurants, optionally filtered by proximity via PostGIS")
    public List<RestaurantResponse> listRestaurants(
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(defaultValue = "10.0") double radiusKm
    ) {
        if (lat != null || lng != null) {
            if (!GeoUtils.isValidCoordinate(lat, lng)) {
                throw new BadRequestException("Both valid lat and lng must be provided together");
            }
            return restaurantRepository.findNearbyActive(lat, lng, radiusKm * 1000.0).stream()
                    .map(RestaurantResponse::from)
                    .toList();
        }
        return restaurantRepository.findByActiveTrue().stream()
                .map(RestaurantResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get restaurant details by ID")
    public RestaurantResponse getRestaurant(@PathVariable UUID id) {
        Restaurant restaurant = restaurantRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant not found: " + id));
        return RestaurantResponse.from(restaurant);
    }
}

