package com.erp.procurement_service.dto;

import com.erp.procurement_service.entity.GoodsReceiptItem;

public record GoodsReceiptItemResponse(
        Long id,
        Long purchaseOrderItemId,
        Long productId,
        Integer receivedQuantity
) {

    public static GoodsReceiptItemResponse from(GoodsReceiptItem item) {
        return new GoodsReceiptItemResponse(
                item.getId(),
                item.getPurchaseOrderItem().getId(),
                item.getPurchaseOrderItem().getProductId(),
                item.getReceivedQuantity()
        );
    }
}
