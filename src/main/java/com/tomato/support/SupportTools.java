package com.tomato.support;

import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.common.security.AuthenticatedUser;
import com.tomato.config.TomatoProperties;
import com.tomato.dispatch.DispatchOffer;
import com.tomato.dispatch.DispatchOfferRepository;
import com.tomato.dispatch.OfferStatus;
import com.tomato.location.RiderLocation;
import com.tomato.location.RiderLocationService;
import com.tomato.order.Order;
import com.tomato.order.OrderEvent;
import com.tomato.order.OrderEventRepository;
import com.tomato.order.OrderRepository;
import com.tomato.order.OrderService;
import com.tomato.order.OrderStatus;
import com.tomato.restaurant.Restaurant;
import com.tomato.restaurant.RestaurantRepository;
import com.tomato.tracking.EtaService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class SupportTools {

    private final OrderRepository orderRepository;
    private final OrderEventRepository orderEventRepository;
    private final OrderService orderService;
    private final RestaurantRepository restaurantRepository;
    private final DispatchOfferRepository dispatchOfferRepository;
    private final RiderLocationService locationService;
    private final EtaService etaService;
    private final int staleSeconds;

    public SupportTools(
            OrderRepository orderRepository,
            OrderEventRepository orderEventRepository,
            OrderService orderService,
            RestaurantRepository restaurantRepository,
            DispatchOfferRepository dispatchOfferRepository,
            RiderLocationService locationService,
            EtaService etaService,
            TomatoProperties properties
    ) {
        this.orderRepository = orderRepository;
        this.orderEventRepository = orderEventRepository;
        this.orderService = orderService;
        this.restaurantRepository = restaurantRepository;
        this.dispatchOfferRepository = dispatchOfferRepository;
        this.locationService = locationService;
        this.etaService = etaService;
        this.staleSeconds = properties.dispatch().riderStaleSeconds();
    }

    private Order loadAuthorizedOrder(UUID orderId, AuthenticatedUser actor) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        orderService.verifyReadAccess(order, actor);
        return order;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getOrderDetails(UUID orderId, AuthenticatedUser actor) {
        Order order = loadAuthorizedOrder(orderId, actor);
        Restaurant rest = restaurantRepository.findById(order.getRestaurantId()).orElse(null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("order_id", order.getId().toString());
        result.put("status", order.getStatus().name());
        result.put("total", order.getTotal());
        result.put("paid", order.isPaid());
        result.put("payment_completed_at", order.getPaymentCompletedAt() != null ? order.getPaymentCompletedAt().toString() : null);
        result.put("restaurant_name", rest != null ? rest.getName() : null);
        result.put("rider_assigned", order.getRiderId() != null);
        result.put("delivery_address", order.getDeliveryAddress());
        result.put("created_at", order.getCreatedAt().toString());
        result.put("accepted_at", order.getAcceptedAt() != null ? order.getAcceptedAt().toString() : null);
        result.put("ready_at", order.getReadyAt() != null ? order.getReadyAt().toString() : null);
        result.put("picked_up_at", order.getPickedUpAt() != null ? order.getPickedUpAt().toString() : null);
        result.put("delivered_at", order.getDeliveredAt() != null ? order.getDeliveredAt().toString() : null);
        result.put("item_count", order.getItems().size());
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getOrderStatus(UUID orderId, AuthenticatedUser actor) {
        Order order = loadAuthorizedOrder(orderId, actor);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("order_id", order.getId().toString());
        result.put("status", order.getStatus().name());
        result.put("paid", order.isPaid());
        result.put("rider_assigned", order.getRiderId() != null);
        result.put("updated_at", order.getUpdatedAt().toString());
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getRiderLocation(UUID orderId, AuthenticatedUser actor) {
        Order order = loadAuthorizedOrder(orderId, actor);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("order_id", order.getId().toString());
        if (order.getRiderId() == null) {
            result.put("available", false);
            result.put("reason", "NO_RIDER_ASSIGNED");
            return result;
        }
        Optional<RiderLocation> locOpt = locationService.getLatestLocation(order.getRiderId());
        if (locOpt.isEmpty()) {
            result.put("available", false);
            result.put("reason", "LOCATION_UNAVAILABLE");
            return result;
        }
        RiderLocation loc = locOpt.get();
        long ageSeconds = Math.max(0, Duration.between(loc.updatedAt(), Instant.now()).getSeconds());
        result.put("available", true);
        result.put("latitude", loc.latitude());
        result.put("longitude", loc.longitude());
        result.put("updated_at", loc.updatedAt().toString());
        result.put("age_seconds", ageSeconds);
        result.put("stale", ageSeconds > staleSeconds);
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getOrderETA(UUID orderId, AuthenticatedUser actor) {
        Order order = loadAuthorizedOrder(orderId, actor);
        Restaurant rest = restaurantRepository.findById(order.getRestaurantId()).orElse(null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("order_id", order.getId().toString());
        result.put("status", order.getStatus().name());
        if (rest == null) {
            result.put("eta_available", false);
            return result;
        }
        if (order.getStatus() == OrderStatus.DELIVERED || order.getStatus() == OrderStatus.CANCELLED) {
            result.put("eta_available", false);
            result.put("eta_minutes", 0);
            return result;
        }
        Optional<RiderLocation> locOpt = order.getRiderId() != null
                ? locationService.getLatestLocation(order.getRiderId())
                : Optional.empty();
        int eta = etaService.estimateMinutes(
                order,
                rest,
                locOpt.map(RiderLocation::latitude).orElse(null),
                locOpt.map(RiderLocation::longitude).orElse(null)
        );
        result.put("eta_available", true);
        result.put("eta_minutes", eta);
        result.put("based_on_live_location", locOpt.isPresent());
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getOrderEvents(UUID orderId, AuthenticatedUser actor) {
        loadAuthorizedOrder(orderId, actor);
        List<OrderEvent> events = orderEventRepository.findByOrderIdOrderBySeqAsc(orderId);
        List<Map<String, Object>> items = events.stream().map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("event_type", e.getEventType());
            m.put("created_at", e.getCreatedAt().toString());
            m.put("metadata", e.getMetadata());
            return m;
        }).toList();
        return Map.of("order_id", orderId.toString(), "events", items);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> analyzeDelay(UUID orderId, AuthenticatedUser actor) {
        Order order = loadAuthorizedOrder(orderId, actor);
        Instant now = Instant.now();
        List<DispatchOffer> offers = dispatchOfferRepository.findByOrderIdOrderByOfferedAtAsc(orderId);
        long expiredOffers = offers.stream().filter(o -> o.getStatus() == OfferStatus.EXPIRED).count();
        long rejectedOffers = offers.stream().filter(o -> o.getStatus() == OfferStatus.REJECTED).count();

        String category = "UNKNOWN";
        String explanation = "No specific delay signal was detected from recorded order events.";

        if (!order.isPaid() && order.getStatus() == OrderStatus.PLACED) {
            category = "PAYMENT_DELAY";
            explanation = "Payment has not yet completed for this order, so the restaurant cannot accept it.";
        } else if (order.getStatus() == OrderStatus.ACCEPTED
                && order.getAcceptedAt() != null
                && Duration.between(order.getAcceptedAt(), now).toMinutes() >= 20) {
            long prepMins = Duration.between(order.getAcceptedAt(), now).toMinutes();
            category = "RESTAURANT_PREPARATION_DELAY";
            explanation = "The order has been in preparation for " + prepMins + " minutes since the restaurant accepted it.";
        } else if (order.getStatus() == OrderStatus.READY && order.getRiderId() == null) {
            if (expiredOffers >= 2 || rejectedOffers >= 2) {
                category = "HIGH_DEMAND";
                explanation = "Dispatch sent " + offers.size() + " offer(s) (" + expiredOffers + " expired, " + rejectedOffers + " rejected) without acceptance.";
            } else {
                category = "RIDER_UNAVAILABLE";
                explanation = "The order is READY and waiting for an eligible online rider to accept the dispatch offer.";
            }
        } else if (order.getRiderId() != null && order.getStatus() != OrderStatus.DELIVERED && order.getStatus() != OrderStatus.CANCELLED) {
            Optional<RiderLocation> locOpt = locationService.getLatestLocation(order.getRiderId());
            if (locOpt.isEmpty() || Duration.between(locOpt.get().updatedAt(), now).getSeconds() > staleSeconds) {
                category = "RIDER_LOCATION_STALE";
                explanation = "The assigned rider's GPS location is missing or older than " + staleSeconds + " seconds.";
            } else if (order.getPickedUpAt() != null && Duration.between(order.getPickedUpAt(), now).toMinutes() >= 30) {
                long transitMins = Duration.between(order.getPickedUpAt(), now).toMinutes();
                category = "TRAFFIC";
                explanation = "The order has been in transit for " + transitMins + " minutes since pickup.";
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("order_id", orderId.toString());
        result.put("delay_category", category);
        result.put("explanation", explanation);
        result.put("total_dispatch_offers", offers.size());
        result.put("expired_offers", expiredOffers);
        result.put("rejected_offers", rejectedOffers);
        return result;
    }

    public Map<String, Object> executeTool(String toolName, UUID orderId, AuthenticatedUser actor) {
        return switch (toolName) {
            case "getOrderDetails" -> getOrderDetails(orderId, actor);
            case "getOrderStatus" -> getOrderStatus(orderId, actor);
            case "getRiderLocation" -> getRiderLocation(orderId, actor);
            case "getOrderETA" -> getOrderETA(orderId, actor);
            case "getOrderEvents" -> getOrderEvents(orderId, actor);
            case "analyzeDelay" -> analyzeDelay(orderId, actor);
            default -> Map.of("error", "Unknown tool: " + toolName);
        };
    }
}

