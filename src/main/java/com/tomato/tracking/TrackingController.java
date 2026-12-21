package com.tomato.tracking;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.common.security.AuthenticatedUser;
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
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
@Tag(name = "Tracking", description = "Real-time Server-Sent Events (SSE) order tracking via Redis Pub/Sub")
public class TrackingController {

    private final OrderRepository orderRepository;
    private final OrderEventRepository orderEventRepository;
    private final OrderService orderService;
    private final RestaurantRepository restaurantRepository;
    private final RiderLocationService locationService;
    private final EtaService etaService;
    private final OrderTrackingRegistry trackingRegistry;
    private final ObjectMapper objectMapper;

    public TrackingController(
            OrderRepository orderRepository,
            OrderEventRepository orderEventRepository,
            OrderService orderService,
            RestaurantRepository restaurantRepository,
            RiderLocationService locationService,
            EtaService etaService,
            OrderTrackingRegistry trackingRegistry,
            ObjectMapper objectMapper
    ) {
        this.orderRepository = orderRepository;
        this.orderEventRepository = orderEventRepository;
        this.orderService = orderService;
        this.restaurantRepository = restaurantRepository;
        this.locationService = locationService;
        this.etaService = etaService;
        this.trackingRegistry = trackingRegistry;
        this.objectMapper = objectMapper;
    }

    @GetMapping(value = "/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Subscribe to real-time SSE updates for an order (supports Last-Event-ID replay)")
    public SseEmitter trackOrder(
            @PathVariable UUID id,
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId,
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + id));
        orderService.verifyReadAccess(order, user);

        SseEmitter emitter = trackingRegistry.register(id);

        try {
            if (lastEventId != null && !lastEventId.isBlank()) {
                replayMissedEvents(id, lastEventId, emitter);
            } else {
                sendInitialSnapshot(order, emitter);
            }

            if (order.getStatus() == OrderStatus.DELIVERED || order.getStatus() == OrderStatus.CANCELLED) {
                emitter.complete();
            }
        } catch (IOException | IllegalStateException e) {
            emitter.completeWithError(e);
        }

        return emitter;
    }

    private void replayMissedEvents(UUID orderId, String lastEventId, SseEmitter emitter) throws IOException {
        long seq;
        try {
            seq = Long.parseLong(lastEventId.trim());
        } catch (NumberFormatException e) {
            return;
        }
        List<OrderEvent> missed = orderEventRepository.findByOrderIdAndSeqGreaterThanOrderBySeqAsc(orderId, seq);
        for (OrderEvent event : missed) {
            Map<String, Object> data = objectMapper.readValue(
                    event.getMetadata(),
                    new TypeReference<Map<String, Object>>() {}
            );
            String sseName = switch (event.getEventType()) {
                case "RIDER_ASSIGNED" -> "rider_assigned";
                case "ORDER_DELIVERED" -> "delivery_completed";
                default -> "order_status";
            };
            emitter.send(SseEmitter.event()
                    .id(String.valueOf(event.getSeq()))
                    .name(sseName)
                    .data(data));
        }
    }

    private void sendInitialSnapshot(Order order, SseEmitter emitter) throws IOException {
        Restaurant restaurant = restaurantRepository.findById(order.getRestaurantId()).orElse(null);
        Optional<RiderLocation> locOpt = (order.getRiderId() != null)
                ? locationService.getLatestLocation(order.getRiderId())
                : Optional.empty();

        Integer etaMinutes = (restaurant != null)
                ? etaService.estimateMinutes(
                        order,
                        restaurant,
                        locOpt.map(RiderLocation::latitude).orElse(null),
                        locOpt.map(RiderLocation::longitude).orElse(null)
                )
                : null;

        Map<String, Object> statusPayload = new LinkedHashMap<>();
        statusPayload.put("order_id", order.getId().toString());
        statusPayload.put("status", order.getStatus().name());
        if (order.getRiderId() != null) {
            statusPayload.put("rider_id", order.getRiderId().toString());
        }
        if (etaMinutes != null) {
            statusPayload.put("eta_minutes", etaMinutes);
        }
        String initialEvent = (order.getStatus() == OrderStatus.DELIVERED) ? "delivery_completed" : "order_status";
        emitter.send(SseEmitter.event().name(initialEvent).data(statusPayload));

        if (locOpt.isPresent()) {
            RiderLocation loc = locOpt.get();
            Map<String, Object> locPayload = new LinkedHashMap<>();
            locPayload.put("order_id", order.getId().toString());
            locPayload.put("latitude", loc.latitude());
            locPayload.put("longitude", loc.longitude());
            if (etaMinutes != null) {
                locPayload.put("eta_minutes", etaMinutes);
            }
            locPayload.put("status", order.getStatus().name());
            emitter.send(SseEmitter.event().name("rider_location").data(locPayload));
        }
    }
}

