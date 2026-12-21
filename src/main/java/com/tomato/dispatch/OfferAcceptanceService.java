package com.tomato.dispatch;

import com.tomato.common.exception.ConflictException;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.common.security.AuthenticatedUser;
import com.tomato.common.security.UserRole;
import com.tomato.config.TomatoProperties;
import com.tomato.location.RiderLocation;
import com.tomato.location.RiderLocationService;
import com.tomato.order.Order;
import com.tomato.order.OrderEvent;
import com.tomato.order.OrderEventService;
import com.tomato.order.OrderRepository;
import com.tomato.order.OrderStatus;
import com.tomato.restaurant.Restaurant;
import com.tomato.restaurant.RestaurantRepository;
import com.tomato.rider.AvailabilityStatus;
import com.tomato.rider.Rider;
import com.tomato.rider.RiderRepository;
import com.tomato.tracking.EtaService;
import com.tomato.tracking.RealtimeEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class OfferAcceptanceService {

    private static final Logger log = LoggerFactory.getLogger(OfferAcceptanceService.class);

    private final DispatchOfferRepository dispatchOfferRepository;
    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final RestaurantRepository restaurantRepository;
    private final RiderLocationService locationService;
    private final OrderEventService orderEventService;
    private final OutboxService outboxService;
    private final EtaService etaService;
    private final RealtimeEventPublisher realtimeEventPublisher;
    private final StringRedisTemplate redisTemplate;
    private final String riderOrdersPrefix;

    public OfferAcceptanceService(
            DispatchOfferRepository dispatchOfferRepository,
            OrderRepository orderRepository,
            RiderRepository riderRepository,
            RestaurantRepository restaurantRepository,
            RiderLocationService locationService,
            OrderEventService orderEventService,
            OutboxService outboxService,
            EtaService etaService,
            RealtimeEventPublisher realtimeEventPublisher,
            StringRedisTemplate redisTemplate,
            TomatoProperties properties
    ) {
        this.dispatchOfferRepository = dispatchOfferRepository;
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
        this.restaurantRepository = restaurantRepository;
        this.locationService = locationService;
        this.orderEventService = orderEventService;
        this.outboxService = outboxService;
        this.etaService = etaService;
        this.realtimeEventPublisher = realtimeEventPublisher;
        this.redisTemplate = redisTemplate;
        this.riderOrdersPrefix = properties.dispatch().redisRiderOrdersPrefix();
    }

    public record OfferItem(UUID offer_id, UUID order_id) {
    }

    public record OffersListResponse(List<OfferItem> offers) {
    }

    public record OfferActionResponse(
            UUID offer_id,
            UUID order_id,
            UUID rider_id,
            String status,
            Instant responded_at
    ) {
    }

    @Transactional(readOnly = true)
    public OffersListResponse listPendingOffers(UUID riderId, AuthenticatedUser actor) {
        verifyRiderAccess(riderId, actor);
        List<OfferItem> items = dispatchOfferRepository.findActivePendingForRider(riderId).stream()
                .map(o -> new OfferItem(o.getId(), o.getOrderId()))
                .toList();
        return new OffersListResponse(items);
    }

    /**
     * Deadlock-free atomic offer acceptance transaction.
     * Strict canonical lock order:
     *   1. orders (SELECT ... FOR UPDATE)
     *   2. riders (SELECT ... FOR UPDATE)
     *   3. dispatch_offers (SELECT ... FOR UPDATE)
     */
    @Transactional
    public OfferActionResponse acceptOffer(UUID riderId, UUID offerId, AuthenticatedUser actor) {
        verifyRiderAccess(riderId, actor);

        // Read target IDs before acquiring locks in canonical order
        DispatchOffer lookup = dispatchOfferRepository.findById(offerId)
                .orElseThrow(() -> new ResourceNotFoundException("Dispatch offer not found: " + offerId));
        if (!lookup.getRiderId().equals(riderId)) {
            throw new ForbiddenException("Offer does not belong to rider " + riderId);
        }

        UUID orderId = lookup.getOrderId();

        // 1. Lock ORDER
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));

        // 2. Lock RIDER
        Rider rider = riderRepository.findByIdForUpdate(riderId)
                .orElseThrow(() -> new ResourceNotFoundException("Rider not found: " + riderId));

        // 3. Lock OFFER
        DispatchOffer offer = dispatchOfferRepository.findByIdForUpdate(offerId)
                .orElseThrow(() -> new ResourceNotFoundException("Dispatch offer not found: " + offerId));

        // 4. Verify ownership & consistency
        if (!offer.getRiderId().equals(riderId) || !offer.getOrderId().equals(orderId)) {
            throw new ForbiddenException("Offer ownership mismatch");
        }

        // 5. Verify order is READY and unassigned
        if (order.getStatus() != OrderStatus.READY) {
            throw new ConflictException("ORDER_NOT_READY", "Order is no longer READY (current: " + order.getStatus() + ")");
        }
        if (order.getRiderId() != null) {
            throw new ConflictException("ORDER_ALREADY_ASSIGNED", "Order has already been assigned to another rider");
        }

        // 6. Verify offer is PENDING
        if (offer.getStatus() != OfferStatus.PENDING) {
            throw new ConflictException("OFFER_NOT_PENDING", "Offer is no longer pending (current: " + offer.getStatus() + ")");
        }

        // 7. Authoritative database clock expiry check
        if (!dispatchOfferRepository.isBeforeDatabaseNow(offer.getExpiresAt())) {
            throw new ConflictException("OFFER_EXPIRED", "Dispatch offer has expired");
        }

        // 8. Verify rider is still online & fresh
        if (rider.getAvailabilityStatus() != AvailabilityStatus.ONLINE) {
            throw new ConflictException("RIDER_OFFLINE", "Rider is currently offline");
        }
        if (!locationService.isFreshOnline(riderId)) {
            throw new ConflictException("RIDER_LOCATION_STALE", "Rider location is stale; please send a GPS update");
        }

        // 9. Atomically reserve rider capacity (guarded by SQL WHERE current_load < capacity AND CHECK constraint)
        int reserved = riderRepository.reserveCapacityAtomic(riderId);
        if (reserved == 0) {
            throw new ConflictException("RIDER_CAPACITY_EXCEEDED", "Rider has no available carrying capacity");
        }

        // 10. Atomically assign rider to order (guarded by SQL WHERE status='READY' AND rider_id IS NULL)
        int assigned = orderRepository.assignRiderAtomic(orderId, riderId);
        if (assigned == 0) {
            throw new ConflictException("ORDER_ALREADY_ASSIGNED", "Order was already assigned concurrently");
        }

        // 11. Mark offer ACCEPTED & cancel any competing offers
        Instant now = Instant.now();
        offer.setStatus(OfferStatus.ACCEPTED);
        offer.setRespondedAt(now);
        dispatchOfferRepository.saveAndFlush(offer);
        dispatchOfferRepository.cancelCompetingOffers(orderId, offerId);

        // 12. Audit event
        OrderEvent event = orderEventService.record(orderId, "RIDER_ASSIGNED", Map.of(
                "offer_id", offerId.toString(),
                "rider_id", riderId.toString(),
                "assigned_at", now.toString()
        ));

        // 13. Register active order in Redis + publish realtime SSE events ONLY after commit
        Optional<RiderLocation> locOpt = locationService.getLatestLocation(riderId);
        Restaurant restaurant = restaurantRepository.findById(order.getRestaurantId()).orElse(null);
        Integer etaMinutes = (restaurant != null)
                ? etaService.estimateMinutes(
                        order,
                        restaurant,
                        locOpt.map(RiderLocation::latitude).orElse(null),
                        locOpt.map(RiderLocation::longitude).orElse(null)
                )
                : null;

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    redisTemplate.opsForSet().add(riderOrdersPrefix + riderId, orderId.toString());
                } catch (Exception e) {
                    log.warn("Failed to register active order {} in Redis for rider {}: {}",
                            orderId, riderId, e.getMessage());
                }
            }
        });

        Map<String, Object> assignedPayload = new LinkedHashMap<>();
        assignedPayload.put("order_id", orderId.toString());
        assignedPayload.put("rider_id", riderId.toString());
        assignedPayload.put("status", order.getStatus().name());
        if (etaMinutes != null) {
            assignedPayload.put("eta_minutes", etaMinutes);
        }
        realtimeEventPublisher.publishAfterCommit(orderId, event.getSeq(), "rider_assigned", assignedPayload);

        if (etaMinutes != null) {
            realtimeEventPublisher.publishAfterCommit(orderId, null, "eta_updated", Map.of(
                    "order_id", orderId.toString(),
                    "eta_minutes", etaMinutes,
                    "status", order.getStatus().name()
            ));
        }

        return new OfferActionResponse(offerId, orderId, riderId, OfferStatus.ACCEPTED.name(), now);
    }

    @Transactional
    public OfferActionResponse rejectOffer(UUID riderId, UUID offerId, AuthenticatedUser actor) {
        verifyRiderAccess(riderId, actor);

        DispatchOffer lookup = dispatchOfferRepository.findById(offerId)
                .orElseThrow(() -> new ResourceNotFoundException("Dispatch offer not found: " + offerId));
        if (!lookup.getRiderId().equals(riderId)) {
            throw new ForbiddenException("Offer does not belong to rider " + riderId);
        }

        Order order = orderRepository.findByIdForUpdate(lookup.getOrderId())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + lookup.getOrderId()));
        DispatchOffer offer = dispatchOfferRepository.findByIdForUpdate(offerId)
                .orElseThrow(() -> new ResourceNotFoundException("Dispatch offer not found: " + offerId));

        if (offer.getStatus() != OfferStatus.PENDING) {
            throw new ConflictException("OFFER_NOT_PENDING", "Offer is no longer pending (current: " + offer.getStatus() + ")");
        }

        Instant now = Instant.now();
        offer.setStatus(OfferStatus.REJECTED);
        offer.setRespondedAt(now);
        dispatchOfferRepository.saveAndFlush(offer);

        orderEventService.record(order.getId(), "OFFER_REJECTED", Map.of(
                "offer_id", offerId.toString(),
                "rider_id", riderId.toString()
        ));

        if (order.getStatus() == OrderStatus.READY && order.getRiderId() == null) {
            outboxService.enqueue(order.getId(), "OFFER_REJECTED_REDISPATCH", Map.of(
                    "order_id", order.getId().toString(),
                    "rejected_offer_id", offerId.toString(),
                    "triggered_at", now.toString()
            ));
        }

        return new OfferActionResponse(offerId, order.getId(), riderId, OfferStatus.REJECTED.name(), now);
    }

    private void verifyRiderAccess(UUID riderId, AuthenticatedUser actor) {
        if (actor.isAdmin()) {
            return;
        }
        if (actor.role() != UserRole.RIDER || !riderId.equals(actor.actorId())) {
            throw new ForbiddenException("A rider can only access their own dispatch offers");
        }
    }
}

