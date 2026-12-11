package com.erp.inventory_service.messaging;

import com.erp.inventory_service.event.GoodsReceiptCreatedEvent;
import com.erp.inventory_service.service.InventoryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class GoodsReceiptCreatedListenerTests {

    @Mock
    private InventoryService inventoryService;

    @InjectMocks
    private GoodsReceiptCreatedListener listener;

    @Test
    void delegatesEventToInventoryService() {
        GoodsReceiptCreatedEvent event = event();

        listener.onGoodsReceiptCreated(event);

        verify(inventoryService).applyGoodsReceipt(event);
    }

    @Test
    void malformedEventIsRejectedSoItCanBeDeadLettered() {
        GoodsReceiptCreatedEvent malformed = new GoodsReceiptCreatedEvent(
                null,
                1L,
                2L,
                3L,
                "GOODS_RECEIPT_CREATED",
                Instant.parse("2026-12-11T10:15:30Z"),
                List.of(new GoodsReceiptCreatedEvent.Item(7L, 1))
        );

        assertThatThrownBy(() -> listener.onGoodsReceiptCreated(malformed))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Malformed");

        verifyNoInteractions(inventoryService);
    }

    @Test
    void itemWithoutPositiveQuantityIsRejected() {
        GoodsReceiptCreatedEvent malformed = new GoodsReceiptCreatedEvent(
                UUID.randomUUID(),
                1L,
                2L,
                3L,
                "GOODS_RECEIPT_CREATED",
                Instant.parse("2026-12-11T10:15:30Z"),
                List.of(new GoodsReceiptCreatedEvent.Item(7L, 0))
        );

        assertThatThrownBy(() -> listener.onGoodsReceiptCreated(malformed))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Malformed");

        verifyNoInteractions(inventoryService);
    }

    private static GoodsReceiptCreatedEvent event() {
        return new GoodsReceiptCreatedEvent(
                UUID.randomUUID(),
                1L,
                2L,
                3L,
                "GOODS_RECEIPT_CREATED",
                Instant.parse("2026-12-11T10:15:30Z"),
                List.of(new GoodsReceiptCreatedEvent.Item(7L, 5))
        );
    }
}
