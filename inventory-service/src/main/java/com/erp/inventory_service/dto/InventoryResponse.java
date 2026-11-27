package com.erp.inventory_service.dto;

import com.erp.inventory_service.entity.Inventory;

import java.time.LocalDateTime;

public record InventoryResponse(
        Long id,
        Long productId,
        int quantity,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static InventoryResponse from(Inventory inventory) {
        return new InventoryResponse(
                inventory.getId(),
                inventory.getProductId(),
                inventory.getQuantity(),
                inventory.getCreatedAt(),
                inventory.getUpdatedAt()
        );
    }
}
