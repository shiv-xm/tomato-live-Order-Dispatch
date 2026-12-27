package com.tomato.admin;

import com.tomato.common.security.AuthenticatedUser;
import com.tomato.config.TomatoProperties;
import com.tomato.dispatch.DispatchOfferRepository;
import com.tomato.dispatch.OfferStatus;
import com.tomato.dispatch.OutboxEventRepository;
import com.tomato.dispatch.SurgeService;
import com.tomato.order.Order;
import com.tomato.order.OrderEventRepository;
import com.tomato.order.OrderRepository;
import com.tomato.order.OrderStatus;
import com.tomato.rider.RiderRepository;
import com.tomato.support.SupportTools;
import com.tomato.tracking.OrderTrackingRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin", description = "Operational metrics, surge telemetry, batch stats, and delay classification (ADMIN role required)")
public class AdminController {

    private final OrderRepository orderRepository;
    private final OrderEventRepository orderEventRepository;
    private final RiderRepository riderRepository;
    private final DispatchOfferRepository offerRepository;
    private final OutboxEventRepository outboxRepository;
    private final OrderTrackingRegistry trackingRegistry;
    private final SurgeService surgeService;
    private final SupportTools supportTools;
    private final TomatoProperties properties;

    public AdminController(
            OrderRepository orderRepository,
            OrderEventRepository orderEventRepository,
            RiderRepository riderRepository,
            DispatchOfferRepository offerRepository,
            OutboxEventRepository outboxRepository,
            OrderTrackingRegistry trackingRegistry,
            SurgeService surgeService,
            SupportTools supportTools,
            TomatoProperties properties
    ) {
        this.orderRepository = orderRepository;
        this.orderEventRepository = orderEventRepository;
        this.riderRepository = riderRepository;
        this.offerRepository = offerRepository;
        this.outboxRepository = outboxRepository;
        this.trackingRegistry = trackingRegistry;
        this.surgeService = surgeService;
        this.supportTools = supportTools;
        this.properties = properties;
    }

    @GetMapping("/metrics")
    @Operation(summary = "Get real-time operational metrics, offer counts, surge state, batching stats, and outbox backlog")
    public Map<String, Object> getMetrics() {
        Map<String, Long> ordersByStatus = new LinkedHashMap<>();
        for (OrderStatus status : OrderStatus.values()) {
            ordersByStatus.put(status.name(), orderRepository.countByStatus(status));
        }

        SurgeService.SurgeSnapshot surge = surgeService.computeSnapshot();

        Map<String, Long> offersByStatus = new LinkedHashMap<>();
        for (OfferStatus status : OfferStatus.values()) {
            offersByStatus.put(status.name(), offerRepository.countByStatus(status));
        }

        boolean rateLimitEnabled = properties.rateLimit() != null && properties.rateLimit().enabled();

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("orders_by_status", ordersByStatus);
        metrics.put("unassigned_ready_orders", surge.unassignedReadyOrders());
        metrics.put("online_riders", surge.onlineRiders());
        metrics.put("offline_riders", surge.offlineRiders());
        metrics.put("demand_to_rider_ratio", surge.demandToRiderRatio());
        metrics.put("surge_multiplier", surge.surgeMultiplier());
        metrics.put("surge_level", surge.surgeLevel());
        metrics.put("effective_search_radius_km", surge.effectiveSearchRadiusKm());
        metrics.put("batched_offers_created", orderEventRepository.countBatchedOffersCreated());
        metrics.put("active_batched_riders", riderRepository.countBatchedRiders());
        metrics.put("rate_limit_enabled", rateLimitEnabled);
        metrics.put("offers_by_status", offersByStatus);
        metrics.put("outbox_pending", outboxRepository.countByStatus("PENDING"));
        metrics.put("outbox_failed", outboxRepository.countByStatus("FAILED"));
        metrics.put("active_sse_streams", trackingRegistry.activeConnections());
        return metrics;
    }

    @GetMapping("/delays")
    @Operation(summary = "Classify operational delay reasons across active non-terminal orders")
    public Map<String, Object> getDelayReport(@AuthenticationPrincipal AuthenticatedUser admin) {
        List<Order> activeOrders = orderRepository.findActiveOrders();
        Map<String, Long> summary = new LinkedHashMap<>();
        summary.put("PAYMENT_DELAY", 0L);
        summary.put("RESTAURANT_PREPARATION_DELAY", 0L);
        summary.put("RIDER_UNAVAILABLE", 0L);
        summary.put("HIGH_DEMAND", 0L);
        summary.put("RIDER_LOCATION_STALE", 0L);
        summary.put("TRAFFIC", 0L);
        summary.put("ON_TRACK", 0L);

        List<Map<String, Object>> delayed = new ArrayList<>();
        for (Order order : activeOrders) {
            Map<String, Object> analysis = supportTools.analyzeDelay(order.getId(), admin);
            String rawCategory = String.valueOf(analysis.get("delay_category"));
            String bucket = "UNKNOWN".equals(rawCategory) ? "ON_TRACK" : rawCategory;
            summary.merge(bucket, 1L, Long::sum);

            if (!"ON_TRACK".equals(bucket) && delayed.size() < 30) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("order_id", order.getId().toString());
                item.put("status", order.getStatus().name());
                item.put("delay_category", bucket);
                item.put("explanation", analysis.get("explanation"));
                item.put("total_dispatch_offers", analysis.get("total_dispatch_offers"));
                item.put("expired_offers", analysis.get("expired_offers"));
                item.put("rejected_offers", analysis.get("rejected_offers"));
                item.put("updated_at", order.getUpdatedAt().toString());
                delayed.add(item);
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total_active_orders", activeOrders.size());
        result.put("total_delayed_orders", activeOrders.size() - summary.getOrDefault("ON_TRACK", 0L));
        result.put("summary_by_category", summary);
        result.put("delayed_orders", delayed);
        return result;
    }
}
