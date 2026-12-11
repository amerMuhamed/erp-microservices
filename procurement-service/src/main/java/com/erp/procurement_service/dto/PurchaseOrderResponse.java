package com.erp.procurement_service.dto;

import com.erp.procurement_service.entity.PurchaseOrder;
import com.erp.procurement_service.entity.PurchaseOrderItem;
import com.erp.procurement_service.entity.PurchaseOrderStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

public record PurchaseOrderResponse(
        Long id,
        Long organizationId,
        Long supplierId,
        String orderNumber,
        PurchaseOrderStatus status,
        BigDecimal totalAmount,
        List<PurchaseOrderItemResponse> items,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static PurchaseOrderResponse from(PurchaseOrder order) {
        List<PurchaseOrderItemResponse> itemResponses = order.getItems().stream()
                .sorted(Comparator.comparing(PurchaseOrderItem::getId, Comparator.nullsLast(Long::compareTo)))
                .map(PurchaseOrderItemResponse::from)
                .toList();

        return new PurchaseOrderResponse(
                order.getId(),
                order.getOrganizationId(),
                order.getSupplierId(),
                order.getOrderNumber(),
                order.getStatus(),
                order.getTotalAmount(),
                itemResponses,
                order.getCreatedAt(),
                order.getUpdatedAt()
        );
    }
}
