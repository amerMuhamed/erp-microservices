package com.erp.inventory_service.service;

import com.erp.inventory_service.dto.InventoryResponse;
import com.erp.inventory_service.entity.Inventory;
import com.erp.inventory_service.exception.InventoryNotFoundException;
import com.erp.inventory_service.repository.InventoryRepository;
import com.erp.inventory_service.service.impl.InventoryServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class InventoryServiceImplTests {

    @Mock
    private InventoryRepository inventoryRepository;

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
}
