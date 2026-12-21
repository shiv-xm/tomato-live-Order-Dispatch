package com.tomato.restaurant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RestaurantRepository extends JpaRepository<Restaurant, UUID> {
    Optional<Restaurant> findByUserId(UUID userId);

    List<Restaurant> findByActiveTrue();

    @Query(value = """
            SELECT r.* FROM restaurants r
            WHERE r.is_active = TRUE
              AND ST_DWithin(
                    r.location,
                    ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography,
                    :radiusMeters
                  )
            ORDER BY ST_Distance(
                    r.location,
                    ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography
                  ) ASC
            """, nativeQuery = true)
    List<Restaurant> findNearbyActive(
            @Param("lat") double lat,
            @Param("lng") double lng,
            @Param("radiusMeters") double radiusMeters
    );
}

