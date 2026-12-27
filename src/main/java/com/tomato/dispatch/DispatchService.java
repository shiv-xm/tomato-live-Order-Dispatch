package com.tomato.dispatch;

import com.tomato.common.util.GeoUtils;
import com.tomato.config.TomatoProperties;
import com.tomato.location.NearbyRider;
import com.tomato.location.RiderLocationService;
import com.tomato.order.Order;
import com.tomato.order.OrderEventService;
import com.tomato.order.OrderRepository;
import com.tomato.order.OrderStatus;
import com.tomato.restaurant.Restaurant;
import com.tomato.restaurant.RestaurantRepository;
import com.tomato.rider.Rider;
import com.tomato.rider.RiderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class DispatchService {

    private static final Logger log = LoggerFactory.getLogger(DispatchService.class);
    private static final String CONSUMER_NAME = "dispatch-worker";
    private static final double SAME_RESTAURANT_KM = 0.8;
    private static final double MAX_BATCH_DETOUR_KM = 2.5;
    private static final double BATCH_SCORE_BONUS_KM = 1.2;
    private static final double NON_BATCH_LOAD_PENALTY_KM = 0.8;
    private static final List<OrderStatus> ACTIVE_STATUSES = List.of(OrderStatus.READY, OrderStatus.PICKED_UP);

    private final ProcessedMessageRepository processedMessageRepository;
    private final OrderRepository orderRepository;
    private final RestaurantRepository restaurantRepository;
    private final RiderRepository riderRepository;
    private final DispatchOfferRepository dispatchOfferRepository;
    private final RiderLocationService locationService;
    private final OrderEventService orderEventService;
    private final OutboxService outboxService;
    private final SurgeService surgeService;
    private final TomatoProperties.Dispatch config;

    public DispatchService(
            ProcessedMessageRepository processedMessageRepository,
            OrderRepository orderRepository,
            RestaurantRepository restaurantRepository,
            RiderRepository riderRepository,
            DispatchOfferRepository dispatchOfferRepository,
            RiderLocationService locationService,
            OrderEventService orderEventService,
            OutboxService outboxService,
            SurgeService surgeService,
            TomatoProperties properties
    ) {
        this.processedMessageRepository = processedMessageRepository;
        this.orderRepository = orderRepository;
        this.restaurantRepository = restaurantRepository;
        this.riderRepository = riderRepository;
        this.dispatchOfferRepository = dispatchOfferRepository;
        this.locationService = locationService;
        this.orderEventService = orderEventService;
        this.outboxService = outboxService;
        this.surgeService = surgeService;
        this.config = properties.dispatch();
    }

    public record ScoredCandidate(
            NearbyRider nearby,
            Rider rider,
            double scoreKm,
            boolean batched,
            UUID batchOrderId,
            double detourKm
    ) {
    }

    @Transactional
    public void processDispatchMessage(DispatchMessage message) {
        if (message == null || message.orderId() == null || message.messageId() == null) {
            return;
        }

        // Idempotent message consumer guard (protects against duplicate RabbitMQ deliveries)
        int inserted = processedMessageRepository.tryMarkProcessed(message.messageId(), CONSUMER_NAME);
        if (inserted == 0) {
            log.debug("Skipping duplicate dispatch message {} for order {}", message.messageId(), message.orderId());
            return;
        }

        dispatchOrder(message.orderId());
    }

    @Transactional
    public boolean dispatchOrder(UUID orderId) {
        // Canonical lock order: lock order first
        Order order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        if (order == null) {
            return false;
        }
        if (order.getStatus() != OrderStatus.READY || order.getRiderId() != null) {
            return false;
        }
        if (dispatchOfferRepository.hasAnyPendingOffer(orderId)) {
            return false;
        }

        long priorAttempts = dispatchOfferRepository.countByOrderId(orderId);
        if (priorAttempts >= config.maxOfferAttempts()) {
            log.warn("Order {} reached max offer attempts ({}); awaiting manual or scheduled retry",
                    orderId, config.maxOfferAttempts());
            return false;
        }

        Restaurant restaurant = restaurantRepository.findById(order.getRestaurantId()).orElse(null);
        if (restaurant == null) {
            return false;
        }

        // Surge-aware search radius expansion when demand exceeds online rider supply
        SurgeService.SurgeSnapshot surge = surgeService.computeSnapshot();
        double radiusKm = surge.effectiveSearchRadiusKm();

        Set<UUID> excludedRiders = new HashSet<>(dispatchOfferRepository.findPreviouslyOfferedRiderIds(orderId));
        List<NearbyRider> nearby = locationService.findNearbyRiders(
                restaurant.getLatitude(),
                restaurant.getLongitude(),
                radiusKm,
                config.maxCandidatesPerQuery()
        );

        List<UUID> candidateIds = nearby.stream()
                .map(NearbyRider::riderId)
                .filter(id -> !excludedRiders.contains(id))
                .filter(locationService::isFreshOnline)
                .toList();

        if (candidateIds.isEmpty()) {
            scheduleRetry(orderId, "NO_NEARBY_FRESH_RIDERS");
            return false;
        }

        Map<UUID, Rider> eligibleMap = riderRepository.findEligibleByIds(candidateIds).stream()
                .collect(Collectors.toMap(Rider::getId, r -> r));

        if (eligibleMap.isEmpty()) {
            scheduleRetry(orderId, "NO_ELIGIBLE_RIDERS_WITH_CAPACITY");
            return false;
        }

        List<ScoredCandidate> ranked = rankCandidates(order, restaurant, nearby, eligibleMap, surge);
        for (ScoredCandidate candidate : ranked) {
            UUID offerId = UUID.randomUUID();
            Instant now = Instant.now();
            Instant expiresAt = now.plusSeconds(config.offerTimeoutSeconds());

            // Use ON CONFLICT DO NOTHING so concurrent inserts never abort the PostgreSQL transaction
            int inserted = dispatchOfferRepository.tryInsertPendingOffer(
                    offerId, orderId, candidate.rider().getId(), now, expiresAt
            );
            if (inserted == 0) {
                log.debug("Offer insert conflict for order {} (already has a pending offer)", orderId);
                return false;
            }

            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("offer_id", offerId.toString());
            metadata.put("rider_id", candidate.rider().getId().toString());
            metadata.put("distance_km", round2(candidate.nearby().distanceKm()));
            metadata.put("score_km", round2(candidate.scoreKm()));
            metadata.put("batched", candidate.batched());
            if (candidate.batchOrderId() != null) {
                metadata.put("batch_order_id", candidate.batchOrderId().toString());
                metadata.put("detour_km", round2(candidate.detourKm()));
            }
            metadata.put("surge_multiplier", surge.surgeMultiplier());
            metadata.put("surge_level", surge.surgeLevel());
            metadata.put("search_radius_km", radiusKm);
            metadata.put("expires_at", expiresAt.toString());

            orderEventService.record(orderId, "OFFER_CREATED", metadata);
            log.info("Created dispatch offer {} for order {} -> rider {} ({} km, batched={}, surge={}x)",
                    offerId, orderId, candidate.rider().getId(),
                    String.format("%.2f", candidate.nearby().distanceKm()),
                    candidate.batched(), surge.surgeMultiplier());
            return true;
        }

        scheduleRetry(orderId, "NO_ELIGIBLE_RIDERS_WITH_CAPACITY");
        return false;
    }

    private List<ScoredCandidate> rankCandidates(
            Order targetOrder,
            Restaurant targetRestaurant,
            List<NearbyRider> nearby,
            Map<UUID, Rider> eligibleMap,
            SurgeService.SurgeSnapshot surge
    ) {
        List<ScoredCandidate> scored = new ArrayList<>();
        boolean isSurge = surge.surgeMultiplier() > 1.0;

        for (NearbyRider n : nearby) {
            Rider rider = eligibleMap.get(n.riderId());
            if (rider == null) continue;

            boolean batched = false;
            UUID batchOrderId = null;
            double detourKm = 0.0;
            double scoreKm = n.distanceKm();

            // Route-aware batching: prefer combining 2 orders sharing restaurant/route when rider has room
            if (rider.getCurrentLoad() > 0 && rider.getCurrentLoad() < rider.getCapacity()) {
                List<Order> activeOrders = orderRepository.findByRiderIdAndStatusIn(rider.getId(), ACTIVE_STATUSES);
                if (!activeOrders.isEmpty()) {
                    Order existing = activeOrders.get(0);
                    Restaurant existingRest = restaurantRepository.findById(existing.getRestaurantId()).orElse(null);
                    detourKm = computeBatchDetourKm(existing, existingRest, targetOrder, targetRestaurant);
                    boolean sameRest = existing.getRestaurantId().equals(targetRestaurant.getId())
                            || (existingRest != null && GeoUtils.haversineKm(
                            existingRest.getLatitude(), existingRest.getLongitude(),
                            targetRestaurant.getLatitude(), targetRestaurant.getLongitude()) <= SAME_RESTAURANT_KM);

                    if (sameRest || detourKm <= MAX_BATCH_DETOUR_KM) {
                        batched = true;
                        batchOrderId = existing.getId();
                        // Slightly stronger batch preference during surge to maximize fleet throughput
                        double bonus = isSurge ? BATCH_SCORE_BONUS_KM * 1.4 : BATCH_SCORE_BONUS_KM;
                        scoreKm = Math.max(0.0, scoreKm - bonus + (detourKm * 0.25));
                    } else {
                        scoreKm += NON_BATCH_LOAD_PENALTY_KM;
                    }
                }
            } else if (isSurge && rider.getCapacity() >= 2) {
                // During surge, slightly prefer high-capacity free riders so they can batch next
                scoreKm = Math.max(0.0, scoreKm - 0.15);
            }

            scored.add(new ScoredCandidate(n, rider, scoreKm, batched, batchOrderId, detourKm));
        }

        scored.sort(Comparator.comparingDouble(ScoredCandidate::scoreKm)
                .thenComparingDouble(c -> c.nearby().distanceKm()));
        return scored;
    }

    static double computeBatchDetourKm(
            Order existingOrder,
            Restaurant existingRest,
            Order newOrder,
            Restaurant newRest
    ) {
        double dropDistance = GeoUtils.haversineKm(
                existingOrder.getDeliveryLatitude(), existingOrder.getDeliveryLongitude(),
                newOrder.getDeliveryLatitude(), newOrder.getDeliveryLongitude()
        );
        double pickupDistance = (existingRest != null && newRest != null)
                ? GeoUtils.haversineKm(
                existingRest.getLatitude(), existingRest.getLongitude(),
                newRest.getLatitude(), newRest.getLongitude())
                : 0.0;
        return pickupDistance + dropDistance;
    }

    private void scheduleRetry(UUID orderId, String reason) {
        log.debug("No eligible rider right now for order {} ({}); scheduling retry in {}s",
                orderId, reason, config.retryDelaySeconds());
        OutboxEvent retry = outboxService.enqueue(orderId, "RE_DISPATCH", Map.of(
                "order_id", orderId.toString(),
                "reason", reason,
                "triggered_at", Instant.now().toString()
        ));
        retry.recordFailure(Instant.now().plusSeconds(config.retryDelaySeconds()), Integer.MAX_VALUE);
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
