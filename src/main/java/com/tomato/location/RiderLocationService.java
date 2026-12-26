package com.tomato.location;

import com.tomato.common.exception.BadRequestException;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.common.security.AuthenticatedUser;
import com.tomato.common.security.UserRole;
import com.tomato.common.util.GeoUtils;
import com.tomato.config.TomatoProperties;
import com.tomato.order.Order;
import com.tomato.order.OrderRepository;
import com.tomato.order.OrderStatus;
import com.tomato.restaurant.Restaurant;
import com.tomato.restaurant.RestaurantRepository;
import com.tomato.rider.RiderRepository;
import com.tomato.tracking.EtaService;
import com.tomato.tracking.RealtimeEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class RiderLocationService {

    private static final Logger log = LoggerFactory.getLogger(RiderLocationService.class);
    private static final String ONLINE_FLAG_PREFIX = "riders:online-flag:";
    private static final Duration ONLINE_FLAG_TTL = Duration.ofSeconds(20);

    private final StringRedisTemplate redisTemplate;
    private final RiderRepository riderRepository;
    private final OrderRepository orderRepository;
    private final RestaurantRepository restaurantRepository;
    private final EtaService etaService;
    private final RealtimeEventPublisher realtimeEventPublisher;
    private final String geoKey;
    private final String seenKey;
    private final String locPrefix;
    private final String riderOrdersPrefix;
    private final int staleSeconds;

    public RiderLocationService(
            StringRedisTemplate redisTemplate,
            RiderRepository riderRepository,
            OrderRepository orderRepository,
            RestaurantRepository restaurantRepository,
            EtaService etaService,
            RealtimeEventPublisher realtimeEventPublisher,
            TomatoProperties properties
    ) {
        this.redisTemplate = redisTemplate;
        this.riderRepository = riderRepository;
        this.orderRepository = orderRepository;
        this.restaurantRepository = restaurantRepository;
        this.etaService = etaService;
        this.realtimeEventPublisher = realtimeEventPublisher;
        TomatoProperties.Dispatch d = properties.dispatch();
        this.geoKey = d.redisGeoKey();
        this.seenKey = d.redisSeenKey();
        this.locPrefix = d.redisLocPrefix();
        this.riderOrdersPrefix = d.redisRiderOrdersPrefix();
        this.staleSeconds = d.riderStaleSeconds();
    }

    public Map<String, Object> updateLocation(UUID riderId, RiderLocationUpdateRequest req, AuthenticatedUser actor) {
        if (!actor.isAdmin() && (actor.role() != UserRole.RIDER || !riderId.equals(actor.actorId()))) {
            throw new ForbiddenException("A rider can only update their own location");
        }
        if (!GeoUtils.isValidCoordinate(req.latitude(), req.longitude())) {
            throw new BadRequestException("Invalid latitude or longitude");
        }
        if (!riderRepository.existsById(riderId)) {
            throw new ResourceNotFoundException("Rider not found: " + riderId);
        }

        Instant now = Instant.now();
        writeLocationToRedis(riderId, req.latitude(), req.longitude(), req.heading(), req.speed(), now);
        markOnlineInDbIfNeeded(riderId, now);
        broadcastActiveOrderUpdates(riderId, req.latitude(), req.longitude());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rider_id", riderId.toString());
        result.put("latitude", req.latitude());
        result.put("longitude", req.longitude());
        result.put("updated_at", now.toString());
        return result;
    }

    public void registerInitialLocation(UUID riderId, double latitude, double longitude, Instant now) {
        writeLocationToRedis(riderId, latitude, longitude, 0.0, 0.0, now);
        try {
            redisTemplate.opsForValue().set(ONLINE_FLAG_PREFIX + riderId, "1", ONLINE_FLAG_TTL);
        } catch (Exception e) {
            log.warn("Failed to set online flag for rider {}: {}", riderId, e.getMessage());
        }
    }

    public void writeLocationToRedis(
            UUID riderId,
            double latitude,
            double longitude,
            Double heading,
            Double speed,
            Instant now
    ) {
        String member = riderId.toString();
        long epochMs = now.toEpochMilli();
        try {
            redisTemplate.opsForGeo().add(geoKey, new Point(longitude, latitude), member);
            redisTemplate.opsForZSet().add(seenKey, member, epochMs);

            String locKey = locPrefix + member;
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("lat", String.valueOf(latitude));
            fields.put("lng", String.valueOf(longitude));
            fields.put("heading", heading != null ? String.valueOf(heading) : "0");
            fields.put("speed", speed != null ? String.valueOf(speed) : "0");
            fields.put("updated_at", String.valueOf(epochMs));
            redisTemplate.opsForHash().putAll(locKey, fields);
            redisTemplate.expire(locKey, Duration.ofMinutes(10));
        } catch (Exception e) {
            log.error("Failed to write rider {} location to Redis: {}", riderId, e.getMessage());
            throw new IllegalStateException("Location index temporarily unavailable", e);
        }
    }

    public Optional<RiderLocation> getLatestLocation(UUID riderId) {
        try {
            Map<Object, Object> entries = redisTemplate.opsForHash().entries(locPrefix + riderId);
            if (entries.isEmpty()) {
                return Optional.empty();
            }
            double lat = Double.parseDouble(String.valueOf(entries.get("lat")));
            double lng = Double.parseDouble(String.valueOf(entries.get("lng")));
            Double heading = entries.get("heading") != null ? Double.parseDouble(String.valueOf(entries.get("heading"))) : null;
            Double speed = entries.get("speed") != null ? Double.parseDouble(String.valueOf(entries.get("speed"))) : null;
            long updatedMs = Long.parseLong(String.valueOf(entries.get("updated_at")));
            return Optional.of(new RiderLocation(lat, lng, heading, speed, Instant.ofEpochMilli(updatedMs)));
        } catch (Exception e) {
            log.warn("Failed to read rider {} location from Redis: {}", riderId, e.getMessage());
            return Optional.empty();
        }
    }

    public boolean isFreshOnline(UUID riderId) {
        try {
            Double lastSeenMs = redisTemplate.opsForZSet().score(seenKey, riderId.toString());
            if (lastSeenMs == null) {
                return false;
            }
            long cutoffMs = Instant.now().minusSeconds(staleSeconds).toEpochMilli();
            return lastSeenMs >= cutoffMs;
        } catch (Exception e) {
            log.warn("Failed to check freshness for rider {} in Redis: {}", riderId, e.getMessage());
            return false;
        }
    }

    public List<NearbyRider> findNearbyRiders(double latitude, double longitude, double radiusKm, int limit) {
        try {
            GeoResults<RedisGeoCommands.GeoLocation<String>> results = redisTemplate.opsForGeo().search(
                    geoKey,
                    GeoReference.fromCoordinate(longitude, latitude),
                    new Distance(radiusKm, Metrics.KILOMETERS),
                    RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs()
                            .includeDistance()
                            .includeCoordinates()
                            .sortAscending()
                            .limit(limit)
            );
            if (results == null) {
                return Collections.emptyList();
            }
            List<NearbyRider> list = new ArrayList<>();
            for (GeoResult<RedisGeoCommands.GeoLocation<String>> r : results.getContent()) {
                RedisGeoCommands.GeoLocation<String> content = r.getContent();
                UUID riderId = UUID.fromString(content.getName());
                double distKm = r.getDistance() != null ? r.getDistance().getValue() : 0.0;
                Point pt = content.getPoint();
                double rLat = pt != null ? pt.getY() : latitude;
                double rLng = pt != null ? pt.getX() : longitude;
                list.add(new NearbyRider(riderId, distKm, rLat, rLng));
            }
            return list;
        } catch (Exception e) {
            log.error("Redis GEOSEARCH failed near ({}, {}): {}", latitude, longitude, e.getMessage());
            return Collections.emptyList();
        }
    }

    public void removeFromActiveGeo(List<UUID> riderIds) {
        if (riderIds.isEmpty()) {
            return;
        }
        try {
            String[] stringMembers = riderIds.stream().map(UUID::toString).toArray(String[]::new);
            Object[] objectMembers = stringMembers;
            redisTemplate.opsForGeo().remove(geoKey, stringMembers);
            redisTemplate.opsForZSet().remove(seenKey, objectMembers);
            for (UUID id : riderIds) {
                redisTemplate.delete(ONLINE_FLAG_PREFIX + id);
            }
        } catch (Exception e) {
            log.warn("Failed to evict stale riders from Redis: {}", e.getMessage());
        }
    }

    private void markOnlineInDbIfNeeded(UUID riderId, Instant now) {
        try {
            String flagKey = ONLINE_FLAG_PREFIX + riderId;
            Boolean isFreshFlag = redisTemplate.hasKey(flagKey);
            if (Boolean.FALSE.equals(isFreshFlag)) {
                // Only hit PostgreSQL once every ~20s instead of every 5s GPS ping
                riderRepository.markOnline(riderId, now);
                redisTemplate.opsForValue().set(flagKey, "1", ONLINE_FLAG_TTL);
            }
        } catch (Exception e) {
            log.warn("Redis online-flag check failed for rider {}; updating DB directly: {}", riderId, e.getMessage());
            riderRepository.markOnline(riderId, now);
        }
    }

    private void broadcastActiveOrderUpdates(UUID riderId, double latitude, double longitude) {
        Set<String> activeOrderIds;
        try {
            activeOrderIds = redisTemplate.opsForSet().members(riderOrdersPrefix + riderId);
        } catch (Exception e) {
            log.warn("Failed to read active orders for rider {} from Redis: {}", riderId, e.getMessage());
            return;
        }
        if (activeOrderIds == null || activeOrderIds.isEmpty()) {
            return;
        }

        for (String orderIdStr : activeOrderIds) {
            try {
                UUID orderId = UUID.fromString(orderIdStr);
                Optional<Order> orderOpt = orderRepository.findById(orderId);
                if (orderOpt.isEmpty()) {
                    redisTemplate.opsForSet().remove(riderOrdersPrefix + riderId, orderIdStr);
                    continue;
                }
                Order order = orderOpt.get();
                if (order.getStatus() == OrderStatus.DELIVERED || order.getStatus() == OrderStatus.CANCELLED) {
                    redisTemplate.opsForSet().remove(riderOrdersPrefix + riderId, orderIdStr);
                    continue;
                }
                Restaurant restaurant = restaurantRepository.findById(order.getRestaurantId()).orElse(null);
                int etaMinutes = (restaurant != null)
                        ? etaService.estimateMinutes(order, restaurant, latitude, longitude)
                        : 0;

                Map<String, Object> locPayload = new LinkedHashMap<>();
                locPayload.put("order_id", order.getId().toString());
                locPayload.put("latitude", latitude);
                locPayload.put("longitude", longitude);
                locPayload.put("eta_minutes", etaMinutes);
                locPayload.put("status", order.getStatus().name());

                realtimeEventPublisher.publishAfterCommit(order.getId(), null, "rider_location", locPayload);

                Map<String, Object> etaPayload = new LinkedHashMap<>();
                etaPayload.put("order_id", order.getId().toString());
                etaPayload.put("eta_minutes", etaMinutes);
                etaPayload.put("status", order.getStatus().name());

                realtimeEventPublisher.publishAfterCommit(order.getId(), null, "eta_updated", etaPayload);
            } catch (Exception e) {
                log.warn("Failed to broadcast location update for order {}: {}", orderIdStr, e.getMessage());
            }
        }
    }
}
