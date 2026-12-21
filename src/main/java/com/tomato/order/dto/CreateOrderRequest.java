package com.tomato.order.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public record CreateOrderRequest(
        @NotNull @JsonAlias("restaurantId") UUID restaurant_id,
        @NotEmpty @Valid List<OrderItemRequest> items,
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") @JsonAlias({"deliveryLatitude", "lat"}) Double delivery_latitude,
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") @JsonAlias({"deliveryLongitude", "lng"}) Double delivery_longitude,
        @NotBlank @Size(max = 500) @JsonAlias("deliveryAddress") String delivery_address
) {
}

