package com.tomato.admin;

import com.tomato.dispatch.DispatchOfferRepository;
import com.tomato.dispatch.OfferStatus;
import com.tomato.dispatch.OutboxEventRepository;
import com.tomato.order.OrderRepository;
import com.tomato.order.OrderStatus;
import com.tomato.rider.AvailabilityStatus;
import com.tomato.rider.RiderRepository;
import com.tomato.tracking.OrderTrackingRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin", description = "Operational metrics and platform health (ADMIN role required)")
public class AdminController {

    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final DispatchOfferRepository offerRepository;
    private final OutboxEventRepository outboxRepository;
    private final OrderTrackingRegistry trackingRegistry;

    public AdminController(
            OrderRepository orderRepository,
            RiderRepository riderRepository,
            DispatchOfferRepository offerRepository,
            OutboxEventRepository outboxRepository,
            OrderTrackingRegistry trackingRegistry
    ) {
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
        this.offerRepository = offerRepository;
        this.outboxRepository = outboxRepository;
        this.trackingRegistry = trackingRegistry;
    }

    @GetMapping("/metrics")
    @Operation(summary = "Get real-time operational metrics, offer counts, outbox backlog, and surge ratio")
    public Map<String, Object> getMetrics() {
        Map<String, Long> ordersByStatus = new LinkedHashMap<>();
        for (OrderStatus status : OrderStatus.values()) {
            ordersByStatus.put(status.name(), orderRepository.countByStatus(status));
        }

        long unassignedReady = orderRepository.countUnassignedReady();
        long onlineRiders = riderRepository.countByAvailabilityStatus(AvailabilityStatus.ONLINE);
        long offlineRiders = riderRepository.countByAvailabilityStatus(AvailabilityStatus.OFFLINE);

        double demandRatio = onlineRiders > 0 ? (double) unassignedReady / onlineRiders : (unassignedReady > 0 ? 3.0 : 0.0);
        double surgeMultiplier = demandRatio <= 1.0 ? 1.0 : Math.min(3.0, Math.round((1.0 + (demandRatio - 1.0) * 0.5) * 100.0) / 100.0);

        Map<String, Long> offersByStatus = new LinkedHashMap<>();
        for (OfferStatus status : OfferStatus.values()) {
            offersByStatus.put(status.name(), offerRepository.countByStatus(status));
        }

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("orders_by_status", ordersByStatus);
        metrics.put("unassigned_ready_orders", unassignedReady);
        metrics.put("online_riders", onlineRiders);
        metrics.put("offline_riders", offlineRiders);
        metrics.put("demand_to_rider_ratio", Math.round(demandRatio * 100.0) / 100.0);
        metrics.put("surge_multiplier", surgeMultiplier);
        metrics.put("offers_by_status", offersByStatus);
        metrics.put("outbox_pending", outboxRepository.countByStatus("PENDING"));
        metrics.put("outbox_failed", outboxRepository.countByStatus("FAILED"));
        metrics.put("active_sse_streams", trackingRegistry.activeConnections());
        return metrics;
    }
}
