package com.erp.inventory_service.service.impl;

import com.erp.inventory_service.dto.InventoryResponse;
import com.erp.inventory_service.entity.Inventory;
import com.erp.inventory_service.event.GoodsReceiptCreatedEvent;
import com.erp.inventory_service.exception.InventoryNotFoundException;
import com.erp.inventory_service.repository.InventoryRepository;
import com.erp.inventory_service.repository.ProcessedGoodsReceiptEventRepository;
import com.erp.inventory_service.service.InventoryService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.TreeMap;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InventoryServiceImpl implements InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryServiceImpl.class);

    private final InventoryRepository inventoryRepository;
    private final ProcessedGoodsReceiptEventRepository processedEventRepository;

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

    @Override
    @Transactional
    public void applyGoodsReceipt(GoodsReceiptCreatedEvent event) {
        int inserted = processedEventRepository.insertIfAbsent(
                event.eventId().toString(),
                LocalDateTime.now()
        );
        if (inserted == 0) {
            log.info(
                    "Ignoring already processed goods receipt event {} for receipt {}",
                    event.eventId(),
                    event.goodsReceiptId()
            );
            return;
        }

        Map<Long, Integer> receivedQuantities = new TreeMap<>();
        for (GoodsReceiptCreatedEvent.Item item : event.items()) {
            receivedQuantities.merge(item.productId(), item.receivedQuantity(), Integer::sum);
        }

        for (Map.Entry<Long, Integer> entry : receivedQuantities.entrySet()) {
            Long productId = entry.getKey();
            int receivedQuantity = entry.getValue();
            Inventory inventory = inventoryRepository.findByProductIdForUpdate(productId)
                    .orElseThrow(() -> new InventoryNotFoundException(
                            "Inventory not found for product id: " + productId));
            inventory.setQuantity(Math.addExact(inventory.getQuantity(), receivedQuantity));
        }
    }

    private Inventory getByIdOrThrow(Long id) {
        return inventoryRepository.findById(id)
                .orElseThrow(() -> new InventoryNotFoundException("Inventory not found with id: " + id));
    }
}
