package com.erp.inventory_service.service;

import com.erp.inventory_service.dto.InventoryResponse;

public interface InventoryService {

    InventoryResponse findById(Long id);

    InventoryResponse findByProductId(Long productId);

    InventoryResponse updateQuantity(Long id, int quantity);

    void createForProduct(Long productId);
}
