package com.erp.procurement_service.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record GoodsReceiptItemRequest(

        @NotNull(message = "Purchase order item id is required")
        @Positive(message = "Purchase order item id must be positive")
        Long purchaseOrderItemId,

        @NotNull(message = "Received quantity is required")
        @Positive(message = "Received quantity must be positive")
        Integer receivedQuantity
) {
}
