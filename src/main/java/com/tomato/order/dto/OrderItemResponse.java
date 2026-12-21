package com.tomato.order.dto;

import com.tomato.order.OrderItem;

import java.math.BigDecimal;
import java.util.UUID;

public record OrderItemResponse(
        UUID id,
        String item_name,
        int quantity,
        BigDecimal unit_price
) {
    public static OrderItemResponse from(OrderItem item) {
        return new OrderItemResponse(item.getId(), item.getItemName(), item.getQuantity(), item.getUnitPrice());
    }
}

