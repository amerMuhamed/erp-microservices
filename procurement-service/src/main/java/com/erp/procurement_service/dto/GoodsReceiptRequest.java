package com.erp.procurement_service.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

public record GoodsReceiptRequest(

        @NotNull(message = "Purchase order id is required")
        @Positive(message = "Purchase order id must be positive")
        Long purchaseOrderId,

        LocalDateTime receivedAt,

        @NotEmpty(message = "At least one received item is required")
        @Valid
        List<GoodsReceiptItemRequest> items
) {
}
