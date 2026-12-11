package com.erp.inventory_service.service;

import com.erp.inventory_service.dto.InventoryResponse;
import com.erp.inventory_service.entity.Inventory;
import com.erp.inventory_service.event.GoodsReceiptCreatedEvent;
import com.erp.inventory_service.exception.InventoryNotFoundException;
import com.erp.inventory_service.repository.InventoryRepository;
import com.erp.inventory_service.repository.ProcessedGoodsReceiptEventRepository;
import com.erp.inventory_service.service.impl.InventoryServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class InventoryServiceImplTests {

    @Mock
    private InventoryRepository inventoryRepository;

    @Mock
    private ProcessedGoodsReceiptEventRepository processedEventRepository;

    @InjectMocks
    private InventoryServiceImpl inventoryService;

    @Test
    void createForProductStoresInventoryWithZeroQuantity() {
        given(inventoryRepository.existsByProductId(7L)).willReturn(false);

        inventoryService.createForProduct(7L);

        ArgumentCaptor<Inventory> captor = ArgumentCaptor.forClass(Inventory.class);
        verify(inventoryRepository).save(captor.capture());
        assertThat(captor.getValue().getProductId()).isEqualTo(7L);
        assertThat(captor.getValue().getQuantity()).isZero();
    }

    @Test
    void createForProductIsIdempotentWhenInventoryAlreadyExists() {
        given(inventoryRepository.existsByProductId(7L)).willReturn(true);

        inventoryService.createForProduct(7L);

        verify(inventoryRepository, never()).save(any(Inventory.class));
    }

    @Test
    void updateQuantityPersistsNewQuantity() {
        Inventory inventory = new Inventory(7L, 0);
        inventory.setId(1L);
        given(inventoryRepository.findById(1L)).willReturn(Optional.of(inventory));
        given(inventoryRepository.saveAndFlush(inventory)).willReturn(inventory);

        InventoryResponse response = inventoryService.updateQuantity(1L, 25);

        assertThat(response.quantity()).isEqualTo(25);
        assertThat(inventory.getQuantity()).isEqualTo(25);
    }

    @Test
    void findByProductIdThrowsWhenMissing() {
        given(inventoryRepository.findByProductId(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> inventoryService.findByProductId(99L))
                .isInstanceOf(InventoryNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    void applyGoodsReceiptIncreasesInventoryUsingReceivedQuantity() {
        Inventory inventory = new Inventory(7L, 5);
        given(processedEventRepository.insertIfAbsent(anyString(), any())).willReturn(1);
        given(inventoryRepository.findByProductIdForUpdate(7L)).willReturn(Optional.of(inventory));

        inventoryService.applyGoodsReceipt(event(7L, 30));

        assertThat(inventory.getQuantity()).isEqualTo(35);
    }

    @Test
    void applyGoodsReceiptIgnoresAlreadyProcessedEvent() {
        given(processedEventRepository.insertIfAbsent(anyString(), any())).willReturn(0);

        inventoryService.applyGoodsReceipt(event(7L, 30));

        verifyNoInteractions(inventoryRepository);
    }

    @Test
    void applyGoodsReceiptAggregatesDuplicateProductLines() {
        Inventory inventory = new Inventory(7L, 0);
        given(processedEventRepository.insertIfAbsent(anyString(), any())).willReturn(1);
        given(inventoryRepository.findByProductIdForUpdate(7L)).willReturn(Optional.of(inventory));

        inventoryService.applyGoodsReceipt(new GoodsReceiptCreatedEvent(
                UUID.randomUUID(),
                10L,
                20L,
                30L,
                "GOODS_RECEIPT_CREATED",
                Instant.parse("2026-12-11T10:15:30Z"),
                List.of(
                        new GoodsReceiptCreatedEvent.Item(7L, 3),
                        new GoodsReceiptCreatedEvent.Item(7L, 4)
                )
        ));

        assertThat(inventory.getQuantity()).isEqualTo(7);
    }

    @Test
    void applyGoodsReceiptThrowsWhenInventoryDoesNotExist() {
        given(processedEventRepository.insertIfAbsent(anyString(), any())).willReturn(1);
        given(inventoryRepository.findByProductIdForUpdate(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> inventoryService.applyGoodsReceipt(event(99L, 1)))
                .isInstanceOf(InventoryNotFoundException.class)
                .hasMessageContaining("99");
    }

    private static GoodsReceiptCreatedEvent event(Long productId, int receivedQuantity) {
        return new GoodsReceiptCreatedEvent(
                UUID.randomUUID(),
                10L,
                20L,
                30L,
                "GOODS_RECEIPT_CREATED",
                Instant.parse("2026-12-11T10:15:30Z"),
                List.of(new GoodsReceiptCreatedEvent.Item(productId, receivedQuantity))
        );
    }
}
