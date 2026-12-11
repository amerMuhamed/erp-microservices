package com.erp.procurement_service.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;

public record PurchaseOrderCreateRequest(

        @NotNull(message = "Organization id is required")
        @Positive(message = "Organization id must be positive")
        Long organizationId,

        @NotNull(message = "Supplier id is required")
        @Positive(message = "Supplier id must be positive")
        Long supplierId,

        @Valid
        List<PurchaseOrderItemRequest> items
) {
}
