package com.erp.procurement_service.dto;

import com.erp.procurement_service.entity.PurchaseOrderItem;

import java.math.BigDecimal;
import java.math.RoundingMode;

public record PurchaseOrderItemResponse(
        Long id,
        Long productId,
        Integer quantity,
        Integer receivedQuantity,
        Integer remainingQuantity,
        BigDecimal unitPrice,
        BigDecimal lineTotal
) {

    public static PurchaseOrderItemResponse from(PurchaseOrderItem item) {
        BigDecimal lineTotal = item.getUnitPrice()
                .multiply(BigDecimal.valueOf(item.getQuantity()))
                .setScale(2, RoundingMode.HALF_UP);

        return new PurchaseOrderItemResponse(
                item.getId(),
                item.getProductId(),
                item.getQuantity(),
                item.getReceivedQuantity(),
                item.getRemainingQuantity(),
                item.getUnitPrice(),
                lineTotal
        );
    }
}
