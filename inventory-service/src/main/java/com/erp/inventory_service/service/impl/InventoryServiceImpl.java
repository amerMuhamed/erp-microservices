package com.erp.inventory_service.service.impl;

import com.erp.inventory_service.dto.InventoryResponse;
import com.erp.inventory_service.entity.Inventory;
import com.erp.inventory_service.exception.InventoryNotFoundException;
import com.erp.inventory_service.repository.InventoryRepository;
import com.erp.inventory_service.service.InventoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InventoryServiceImpl implements InventoryService {

    private final InventoryRepository inventoryRepository;

    @Override
    public InventoryResponse findById(Long id) {
        return InventoryResponse.from(getByIdOrThrow(id));
    }

    @Override
    public InventoryResponse findByProductId(Long productId) {
        Inventory inventory = inventoryRepository.findByProductId(productId)
                .orElseThrow(() -> new InventoryNotFoundException("Inventory not found for product id: " + productId));
        return InventoryResponse.from(inventory);
    }

    @Override
    @Transactional
    public InventoryResponse updateQuantity(Long id, int quantity) {
        Inventory inventory = getByIdOrThrow(id);
        inventory.setQuantity(quantity);
        return InventoryResponse.from(inventoryRepository.saveAndFlush(inventory));
    }

    @Override
    @Transactional
    public void createForProduct(Long productId) {
        if (inventoryRepository.existsByProductId(productId)) {
            return;
        }
        inventoryRepository.save(new Inventory(productId, 0));
    }

    private Inventory getByIdOrThrow(Long id) {
        return inventoryRepository.findById(id)
                .orElseThrow(() -> new InventoryNotFoundException("Inventory not found with id: " + id));
    }
}
