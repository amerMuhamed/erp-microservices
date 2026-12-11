package com.erp.procurement_service.dto;

import com.erp.procurement_service.entity.GoodsReceipt;
import com.erp.procurement_service.entity.GoodsReceiptItem;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

public record GoodsReceiptResponse(
        Long id,
        String receiptNumber,
        Long purchaseOrderId,
        LocalDateTime receivedAt,
        LocalDateTime createdAt,
        List<GoodsReceiptItemResponse> items
) {

    public static GoodsReceiptResponse from(GoodsReceipt receipt) {
        List<GoodsReceiptItemResponse> itemResponses = receipt.getItems().stream()
                .sorted(Comparator.comparing(GoodsReceiptItem::getId, Comparator.nullsLast(Long::compareTo)))
                .map(GoodsReceiptItemResponse::from)
                .toList();

        return new GoodsReceiptResponse(
                receipt.getId(),
                receipt.getReceiptNumber(),
                receipt.getPurchaseOrder().getId(),
                receipt.getReceivedAt(),
                receipt.getCreatedAt(),
                itemResponses
        );
    }
}
