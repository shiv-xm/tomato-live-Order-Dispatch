package com.tomato.order.dto;

import com.tomato.order.Order;
import com.tomato.order.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        OrderStatus status,
        BigDecimal total,
        UUID customer_id,
        UUID restaurant_id,
        UUID rider_id,
        double delivery_latitude,
        double delivery_longitude,
        String delivery_address,
        Instant payment_completed_at,
        Instant accepted_at,
        Instant ready_at,
        Instant picked_up_at,
        Instant delivered_at,
        Instant cancelled_at,
        String cancellation_reason,
        List<OrderItemResponse> items,
        Instant created_at,
        Instant updated_at
) {
    public static OrderResponse from(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getStatus(),
                order.getTotal(),
                order.getCustomerId(),
                order.getRestaurantId(),
                order.getRiderId(),
                order.getDeliveryLatitude(),
                order.getDeliveryLongitude(),
                order.getDeliveryAddress(),
                order.getPaymentCompletedAt(),
                order.getAcceptedAt(),
                order.getReadyAt(),
                order.getPickedUpAt(),
                order.getDeliveredAt(),
                order.getCancelledAt(),
                order.getCancellationReason(),
                order.getItems().stream().map(OrderItemResponse::from).toList(),
                order.getCreatedAt(),
                order.getUpdatedAt()
        );
    }
}

