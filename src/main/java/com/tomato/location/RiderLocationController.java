package com.tomato.location;

import com.tomato.common.exception.ForbiddenException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.common.security.AuthenticatedUser;
import com.tomato.common.security.UserRole;
import com.tomato.dispatch.SurgeService;
import com.tomato.order.Order;
import com.tomato.order.OrderRepository;
import com.tomato.order.OrderStatus;
import com.tomato.rider.Rider;
import com.tomato.rider.RiderRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
@Tag(name = "Rider Location", description = "High-frequency GPS ingestion into Redis GEO and live rider status")
public class RiderLocationController {

    private static final List<OrderStatus> ACTIVE_STATUSES = List.of(OrderStatus.READY, OrderStatus.PICKED_UP);

    private final RiderLocationService locationService;
    private final RiderRepository riderRepository;
    private final OrderRepository orderRepository;
    private final SurgeService surgeService;

    public RiderLocationController(
            RiderLocationService locationService,
            RiderRepository riderRepository,
            OrderRepository orderRepository,
            SurgeService surgeService
    ) {
        this.locationService = locationService;
        this.riderRepository = riderRepository;
        this.orderRepository = orderRepository;
        this.surgeService = surgeService;
    }

    @PostMapping("/{id}/location")
    @Operation(summary = "Update rider GPS location in Redis GEO (5s cadence)")
    public Map<String, Object> updateLocation(
            @PathVariable UUID id,
            @Valid @RequestBody RiderLocationUpdateRequest request,
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        return locationService.updateLocation(id, request, user);
    }

    @GetMapping("/{id}/status")
    @Operation(summary = "Get live rider availability, capacity, Redis GEO freshness, batch state, and city surge")
    public Map<String, Object> getRiderStatus(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        if (!user.isAdmin() && (user.role() != UserRole.RIDER || !id.equals(user.actorId()))) {
            throw new ForbiddenException("A rider can only inspect their own status");
        }
        Rider rider = riderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rider not found: " + id));
        Optional<RiderLocation> locOpt = locationService.getLatestLocation(id);
        boolean fresh = locationService.isFreshOnline(id);
        List<Order> activeOrders = orderRepository.findByRiderIdAndStatusIn(id, ACTIVE_STATUSES);
        SurgeService.SurgeSnapshot surge = surgeService.computeSnapshot();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rider_id", rider.getId().toString());
        result.put("availability_status", rider.getAvailabilityStatus().name());
        result.put("capacity", rider.getCapacity());
        result.put("current_load", rider.getCurrentLoad());
        result.put("available_slots", Math.max(0, rider.getCapacity() - rider.getCurrentLoad()));
        result.put("is_batched", rider.getCurrentLoad() >= 2);
        result.put("is_fresh_online", fresh);
        result.put("last_location_at", rider.getLastLocationAt() != null ? rider.getLastLocationAt().toString() : null);
        result.put("active_order_ids", activeOrders.stream().map(o -> o.getId().toString()).toList());
        result.put("surge_multiplier", surge.surgeMultiplier());
        result.put("surge_level", surge.surgeLevel());
        if (locOpt.isPresent()) {
            RiderLocation loc = locOpt.get();
            Map<String, Object> locMap = new LinkedHashMap<>();
            locMap.put("latitude", loc.latitude());
            locMap.put("longitude", loc.longitude());
            locMap.put("heading", loc.heading());
            locMap.put("speed", loc.speed());
            locMap.put("updated_at", loc.updatedAt().toString());
            result.put("latest_location", locMap);
        } else {
            result.put("latest_location", null);
        }
        return result;
    }
}
