package com.tomato.tracking;

import com.tomato.common.util.GeoUtils;
import com.tomato.config.TomatoProperties;
import com.tomato.order.Order;
import com.tomato.order.OrderStatus;
import com.tomato.restaurant.Restaurant;
import org.springframework.stereotype.Service;

@Service
public class EtaService {

    private final double averageSpeedKmh;
    private final int pickupBufferMinutes;
    private final int dropoffBufferMinutes;
    private final int defaultPrepMinutes;

    public EtaService(TomatoProperties properties) {
        TomatoProperties.Eta eta = properties.eta();
        this.averageSpeedKmh = eta.averageSpeedKmh();
        this.pickupBufferMinutes = eta.pickupBufferMinutes();
        this.dropoffBufferMinutes = eta.dropoffBufferMinutes();
        this.defaultPrepMinutes = eta.defaultPrepMinutes();
    }

    public int estimateMinutes(
            Order order,
            Restaurant restaurant,
            Double riderLat,
            Double riderLng
    ) {
        double restToCustKm = GeoUtils.haversineKm(
                restaurant.getLatitude(), restaurant.getLongitude(),
                order.getDeliveryLatitude(), order.getDeliveryLongitude()
        );

        OrderStatus status = order.getStatus();
        if (status == OrderStatus.DELIVERED || status == OrderStatus.CANCELLED) {
            return 0;
        }

        if (status == OrderStatus.PICKED_UP) {
            double remainingKm = (riderLat != null && riderLng != null)
                    ? GeoUtils.haversineKm(riderLat, riderLng, order.getDeliveryLatitude(), order.getDeliveryLongitude())
                    : restToCustKm;
            return Math.max(1, travelMinutes(remainingKm) + dropoffBufferMinutes);
        }

        double riderToRestKm = (riderLat != null && riderLng != null)
                ? GeoUtils.haversineKm(riderLat, riderLng, restaurant.getLatitude(), restaurant.getLongitude())
                : 0.0;

        int prepMinutes = switch (status) {
            case PLACED -> defaultPrepMinutes;
            case ACCEPTED -> Math.max(5, defaultPrepMinutes / 2);
            case READY -> 0;
            default -> 0;
        };

        int total = prepMinutes
                + travelMinutes(riderToRestKm)
                + (riderLat != null ? pickupBufferMinutes : 0)
                + travelMinutes(restToCustKm)
                + dropoffBufferMinutes;

        return Math.max(1, total);
    }

    private int travelMinutes(double distanceKm) {
        if (distanceKm <= 0.0) {
            return 0;
        }
        return (int) Math.ceil((distanceKm / averageSpeedKmh) * 60.0);
    }
}

