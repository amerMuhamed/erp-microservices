package com.erp.inventory_service.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record UpdateQuantityRequest(

        @NotNull(message = "Quantity is required")
        @PositiveOrZero(message = "Quantity must not be negative")
        Integer quantity
) {
}
