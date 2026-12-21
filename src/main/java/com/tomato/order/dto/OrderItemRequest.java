package com.tomato.order.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record OrderItemRequest(
        @NotBlank @Size(max = 255) @JsonAlias({"itemName", "name"}) String item_name,
        @NotNull @Min(1) @Max(100) Integer quantity,
        @NotNull @DecimalMin(value = "0.01") @JsonAlias({"unitPrice", "price"}) BigDecimal unit_price
) {
}

