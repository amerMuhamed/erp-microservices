package com.erp.inventory_service.messaging;

import com.erp.inventory_service.event.ProductCreatedEvent;
import com.erp.inventory_service.service.InventoryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class ProductCreatedListenerTests {

    @Mock
    private InventoryService inventoryService;

    @InjectMocks
    private ProductCreatedListener listener;

    @Test
    void delegatesEventToInventoryService() {
        ProductCreatedEvent event = event(5L);

        listener.onProductCreated(event);

        verify(inventoryService).createForProduct(5L);
    }

    @Test
    void duplicateInventoryViolationIsAcknowledgedWithoutRetry() {
        ProductCreatedEvent event = event(5L);
        willThrow(new DataIntegrityViolationException("duplicate product id"))
                .given(inventoryService).createForProduct(5L);

        assertThatCode(() -> listener.onProductCreated(event)).doesNotThrowAnyException();

        then(inventoryService).should().createForProduct(5L);
    }

    @Test
    void malformedEventIsRejectedSoItCanBeDeadLettered() {
        ProductCreatedEvent malformed = new ProductCreatedEvent(
                null,
                5L,
                "PRODUCT_CREATED",
                Instant.parse("2026-11-07T10:15:30Z")
        );

        assertThatThrownBy(() -> listener.onProductCreated(malformed))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Malformed");

        verifyNoInteractions(inventoryService);
    }

    private static ProductCreatedEvent event(Long productId) {
        return new ProductCreatedEvent(
                UUID.randomUUID(),
                productId,
                "PRODUCT_CREATED",
                Instant.parse("2026-11-07T10:15:30Z")
        );
    }
}
