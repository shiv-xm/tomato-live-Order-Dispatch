package com.tomato.dispatch;

import com.tomato.config.TomatoProperties;
import com.tomato.order.OrderRepository;
import com.tomato.rider.AvailabilityStatus;
import com.tomato.rider.RiderRepository;
import org.springframework.stereotype.Service;

/**
 * Computes real-time city surge state from unassigned READY demand vs ONLINE riders.
 * Used by both DispatchService (surge-aware radius/scoring) and AdminController (ops telemetry).
 */
@Service
public class SurgeService {

    public record SurgeSnapshot(
            long unassignedReadyOrders,
            long onlineRiders,
            long offlineRiders,
            double demandToRiderRatio,
            double surgeMultiplier,
            String surgeLevel,
            double effectiveSearchRadiusKm
    ) {
    }

    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final double baseSearchRadiusKm;

    public SurgeService(
            OrderRepository orderRepository,
            RiderRepository riderRepository,
            TomatoProperties properties
    ) {
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
        this.baseSearchRadiusKm = properties.dispatch().searchRadiusKm();
    }

    public SurgeSnapshot computeSnapshot() {
        long unassignedReady = orderRepository.countUnassignedReady();
        long onlineRiders = riderRepository.countByAvailabilityStatus(AvailabilityStatus.ONLINE);
        long offlineRiders = riderRepository.countByAvailabilityStatus(AvailabilityStatus.OFFLINE);

        double demandRatio = onlineRiders > 0
                ? (double) unassignedReady / onlineRiders
                : (unassignedReady > 0 ? 3.0 : 0.0);
        double multiplier = demandRatio <= 1.0
                ? 1.0
                : Math.min(3.0, Math.round((1.0 + (demandRatio - 1.0) * 0.5) * 100.0) / 100.0);

        String level = classifyLevel(multiplier);
        double effectiveRadius = computeEffectiveRadiusKm(baseSearchRadiusKm, level);

        return new SurgeSnapshot(
                unassignedReady,
                onlineRiders,
                offlineRiders,
                Math.round(demandRatio * 100.0) / 100.0,
                multiplier,
                level,
                Math.round(effectiveRadius * 100.0) / 100.0
        );
    }

    public static String classifyLevel(double multiplier) {
        if (multiplier >= 2.25) return "CRITICAL";
        if (multiplier >= 1.50) return "HIGH";
        if (multiplier > 1.00) return "ELEVATED";
        return "NORMAL";
    }

    public static double computeEffectiveRadiusKm(double baseKm, String surgeLevel) {
        double factor = switch (surgeLevel) {
            case "CRITICAL" -> 1.6;
            case "HIGH" -> 1.4;
            case "ELEVATED" -> 1.2;
            default -> 1.0;
        };
        return Math.min(20.0, baseKm * factor);
    }
}
