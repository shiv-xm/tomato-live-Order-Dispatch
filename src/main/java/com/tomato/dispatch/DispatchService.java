package com.tomato.dispatch;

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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class DispatchService {

    private static final Logger log = LoggerFactory.getLogger(DispatchService.class);
    private static final String CONSUMER_NAME = "dispatch-worker";

    private final ProcessedMessageRepository processedMessageRepository;
    private final OrderRepository orderRepository;
    private final RestaurantRepository restaurantRepository;
    private final RiderRepository riderRepository;
    private final DispatchOfferRepository dispatchOfferRepository;
    private final RiderLocationService locationService;
    private final OrderEventService orderEventService;
    private final OutboxService outboxService;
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
        this.config = properties.dispatch();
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
        if (dispatchOfferRepository.hasActivePendingOffer(orderId)) {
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

        Set<UUID> excludedRiders = new HashSet<>(dispatchOfferRepository.findPreviouslyOfferedRiderIds(orderId));
        List<NearbyRider> nearby = locationService.findNearbyRiders(
                restaurant.getLatitude(),
                restaurant.getLongitude(),
                config.searchRadiusKm(),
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

        for (NearbyRider candidate : nearby) {
            Rider rider = eligibleMap.get(candidate.riderId());
            if (rider == null) {
                continue;
            }
            Instant now = Instant.now();
            Instant expiresAt = now.plusSeconds(config.offerTimeoutSeconds());
            try {
                DispatchOffer offer = dispatchOfferRepository.saveAndFlush(
                        new DispatchOffer(orderId, rider.getId(), now, expiresAt)
                );
                orderEventService.record(orderId, "OFFER_CREATED", Map.of(
                        "offer_id", offer.getId().toString(),
                        "rider_id", rider.getId().toString(),
                        "distance_km", Math.round(candidate.distanceKm() * 100.0) / 100.0,
                        "expires_at", expiresAt.toString()
                ));
                log.info("Created dispatch offer {} for order {} -> rider {} ({} km)",
                        offer.getId(), orderId, rider.getId(),
                        String.format("%.2f", candidate.distanceKm()));
                return true;
            } catch (DataIntegrityViolationException ex) {
                // Another concurrent worker already created an active pending offer for this order
                log.debug("Offer insert conflict for order {} (likely already offered concurrently)", orderId);
                return false;
            }
        }

        scheduleRetry(orderId, "NO_ELIGIBLE_RIDERS_WITH_CAPACITY");
        return false;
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
}

