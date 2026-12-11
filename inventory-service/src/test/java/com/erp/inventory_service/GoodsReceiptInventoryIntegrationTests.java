package com.erp.inventory_service;

import com.erp.inventory_service.entity.Inventory;
import com.erp.inventory_service.event.GoodsReceiptCreatedEvent;
import com.erp.inventory_service.exception.InventoryNotFoundException;
import com.erp.inventory_service.repository.InventoryRepository;
import com.erp.inventory_service.repository.ProcessedGoodsReceiptEventRepository;
import com.erp.inventory_service.service.InventoryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class GoodsReceiptInventoryIntegrationTests {

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private ProcessedGoodsReceiptEventRepository processedEventRepository;

    private ExecutorService executor;

    @BeforeEach
    void setUp() {
        processedEventRepository.deleteAll();
        inventoryRepository.deleteAll();
        executor = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    @Test
    void increasesInventoryByReceivedQuantity() {
        inventoryRepository.saveAndFlush(new Inventory(7001L, 5));
        GoodsReceiptCreatedEvent event = event(UUID.randomUUID(), 7001L, 30);

        inventoryService.applyGoodsReceipt(event);

        assertThat(inventoryRepository.findByProductId(7001L).orElseThrow().getQuantity())
                .isEqualTo(35);
        assertThat(processedEventRepository.existsByEventId(event.eventId().toString())).isTrue();
    }

    @Test
    void duplicateDeliveryDoesNotIncreaseInventoryTwice() {
        inventoryRepository.saveAndFlush(new Inventory(7002L, 0));
        GoodsReceiptCreatedEvent event = event(UUID.randomUUID(), 7002L, 30);

        inventoryService.applyGoodsReceipt(event);
        inventoryService.applyGoodsReceipt(event);

        assertThat(inventoryRepository.findByProductId(7002L).orElseThrow().getQuantity())
                .isEqualTo(30);
        assertThat(processedEventRepository.count()).isEqualTo(1);
    }

    @Test
    void partialReceiptEventsAccumulateIndependently() {
        inventoryRepository.saveAndFlush(new Inventory(7003L, 0));

        inventoryService.applyGoodsReceipt(event(UUID.randomUUID(), 7003L, 30));
        inventoryService.applyGoodsReceipt(event(UUID.randomUUID(), 7003L, 20));

        assertThat(inventoryRepository.findByProductId(7003L).orElseThrow().getQuantity())
                .isEqualTo(50);
        assertThat(processedEventRepository.count()).isEqualTo(2);
    }

    @Test
    void failedProcessingRollsBackMarkerAndCanBeRetried() {
        GoodsReceiptCreatedEvent event = event(UUID.randomUUID(), 7004L, 15);

        assertThatThrownBy(() -> inventoryService.applyGoodsReceipt(event))
                .isInstanceOf(InventoryNotFoundException.class);

        assertThat(processedEventRepository.count()).isZero();
        assertThat(inventoryRepository.findByProductId(7004L)).isEmpty();

        inventoryRepository.saveAndFlush(new Inventory(7004L, 0));
        inventoryService.applyGoodsReceipt(event);

        assertThat(inventoryRepository.findByProductId(7004L).orElseThrow().getQuantity())
                .isEqualTo(15);
        assertThat(processedEventRepository.existsByEventId(event.eventId().toString())).isTrue();
    }

    @Test
    void concurrentEventsDoNotLoseQuantityUpdates() throws Exception {
        inventoryRepository.saveAndFlush(new Inventory(7005L, 0));
        GoodsReceiptCreatedEvent first = event(UUID.randomUUID(), 7005L, 10);
        GoodsReceiptCreatedEvent second = event(UUID.randomUUID(), 7005L, 20);

        runConcurrently(first, second);

        assertThat(inventoryRepository.findByProductId(7005L).orElseThrow().getQuantity())
                .isEqualTo(30);
        assertThat(processedEventRepository.count()).isEqualTo(2);
    }

    @Test
    void concurrentDuplicateDeliveryIsProcessedOnlyOnce() throws Exception {
        inventoryRepository.saveAndFlush(new Inventory(7006L, 0));
        GoodsReceiptCreatedEvent event = event(UUID.randomUUID(), 7006L, 25);

        runConcurrently(event, event);

        assertThat(inventoryRepository.findByProductId(7006L).orElseThrow().getQuantity())
                .isEqualTo(25);
        assertThat(processedEventRepository.count()).isEqualTo(1);
    }

    private void runConcurrently(
            GoodsReceiptCreatedEvent first,
            GoodsReceiptCreatedEvent second
    ) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Future<?> firstResult = executor.submit(() -> applyWhenReleased(first, ready, start));
        Future<?> secondResult = executor.submit(() -> applyWhenReleased(second, ready, start));

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        firstResult.get(10, TimeUnit.SECONDS);
        secondResult.get(10, TimeUnit.SECONDS);
    }

    private void applyWhenReleased(
            GoodsReceiptCreatedEvent event,
            CountDownLatch ready,
            CountDownLatch start
    ) {
        ready.countDown();
        try {
            if (!start.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting to start concurrent processing");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
        inventoryService.applyGoodsReceipt(event);
    }

    private static GoodsReceiptCreatedEvent event(UUID eventId, long productId, int quantity) {
        return new GoodsReceiptCreatedEvent(
                eventId,
                10L,
                20L,
                30L,
                "GOODS_RECEIPT_CREATED",
                Instant.parse("2026-12-11T10:15:30Z"),
                List.of(new GoodsReceiptCreatedEvent.Item(productId, quantity))
        );
    }
}
