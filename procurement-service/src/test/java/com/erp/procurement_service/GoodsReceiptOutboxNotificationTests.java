package com.erp.procurement_service;

import com.erp.procurement_service.client.ReferenceDataClient;
import com.erp.procurement_service.dto.GoodsReceiptItemRequest;
import com.erp.procurement_service.dto.GoodsReceiptRequest;
import com.erp.procurement_service.dto.GoodsReceiptResponse;
import com.erp.procurement_service.dto.PurchaseOrderCreateRequest;
import com.erp.procurement_service.dto.PurchaseOrderItemRequest;
import com.erp.procurement_service.dto.PurchaseOrderResponse;
import com.erp.procurement_service.entity.OutboxEvent;
import com.erp.procurement_service.entity.OutboxStatus;
import com.erp.procurement_service.messaging.OutboxEventPublisher;
import com.erp.procurement_service.messaging.OutboxPublisherWorker;
import com.erp.procurement_service.repository.GoodsReceiptRepository;
import com.erp.procurement_service.repository.OutboxEventRepository;
import com.erp.procurement_service.service.GoodsReceiptService;
import com.erp.procurement_service.service.PurchaseOrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringBootTest(properties = {
        "app.outbox.enabled=true",
        "app.outbox.publish-interval-ms=3600000"
})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class GoodsReceiptOutboxNotificationTests {

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private GoodsReceiptService goodsReceiptService;

    @Autowired
    private GoodsReceiptRepository goodsReceiptRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private OutboxPublisherWorker outboxPublisherWorker;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private OutboxEventPublisher outboxEventPublisher;

    @MockitoBean
    private ReferenceDataClient referenceDataClient;

    @BeforeEach
    void clearOutbox() {
        outboxEventRepository.deleteAllInBatch();
    }

    @Test
    void afterCommitNotificationPublishesOutboxEventAsynchronously() throws Exception {
        AtomicReference<String> publishingThread = new AtomicReference<>();
        given(outboxEventPublisher.publish(any(OutboxEvent.class)))
                .willAnswer(invocation -> {
                    publishingThread.set(Thread.currentThread().getName());
                    return confirmed(invocation.getArgument(0));
                });
        ApprovedOrder order = createApprovedOrder(50);

        GoodsReceiptResponse receipt = receive(order, 30);
        OutboxEvent event = awaitOutboxFor(receipt.id());

        awaitStatus(event.getId(), OutboxStatus.PUBLISHED);

        verify(outboxEventPublisher).publish(any(OutboxEvent.class));
        assertThat(publishingThread.get()).startsWith("outbox-notify-");
    }

    @Test
    void scheduledWorkerPublishesCommittedPendingEventWithoutNotification() {
        given(outboxEventPublisher.publish(any(OutboxEvent.class)))
                .willAnswer(invocation -> confirmed(invocation.getArgument(0)));
        String eventId = "6f1c9f1e-4d1a-4f0e-9f8a-2f6a1b7c8d90";
        OutboxEvent event = outboxEventRepository.saveAndFlush(new OutboxEvent(
                eventId,
                "GOODS_RECEIPT_CREATED",
                999L,
                """
                        {"eventId":"%s","goodsReceiptId":999,"purchaseOrderId":1,
                         "organizationId":1,"eventType":"GOODS_RECEIPT_CREATED",
                         "receivedAt":"2026-12-11T10:15:30Z",
                         "items":[{"productId":10,"receivedQuantity":1}]}
                        """.formatted(eventId).trim()
        ));

        outboxPublisherWorker.publishPendingEvents();

        assertThat(outboxEventRepository.findById(event.getId()).orElseThrow().getStatus())
                .isEqualTo(OutboxStatus.PUBLISHED);
        verify(outboxEventPublisher).publish(any(OutboxEvent.class));
    }

    @Test
    void rolledBackReceiptDoesNotPublishAnything() throws Exception {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        ApprovedOrder order = createApprovedOrder(50);

        assertThatThrownBy(() -> transactionTemplate.execute(status -> {
            receive(order, 30);
            throw new IllegalStateException("force rollback");
        })).isInstanceOf(IllegalStateException.class);

        Thread.sleep(300);

        verifyNoInteractions(outboxEventPublisher);
        assertThat(goodsReceiptRepository.findAllByPurchaseOrderIdOrderByIdAsc(order.id()))
                .isEmpty();
        assertThat(outboxEventRepository.count()).isZero();
    }

    private OutboxEvent awaitOutboxFor(long goodsReceiptId) throws InterruptedException {
        awaitCondition(
                () -> outboxEventRepository.findAll().stream()
                        .anyMatch(event -> event.getAggregateId().equals(goodsReceiptId)),
                "outbox event was not persisted for goods receipt " + goodsReceiptId
        );
        return outboxEventRepository.findAll().stream()
                .filter(event -> event.getAggregateId().equals(goodsReceiptId))
                .findFirst()
                .orElseThrow();
    }

    private void awaitStatus(Long eventId, OutboxStatus status) throws InterruptedException {
        awaitCondition(
                () -> outboxEventRepository.findById(eventId)
                        .map(event -> event.getStatus() == status)
                        .orElse(false),
                "outbox event " + eventId + " did not reach " + status
        );
    }

    private void awaitCondition(BooleanSupplier condition, String failureMessage)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError(failureMessage);
    }

    private GoodsReceiptResponse receive(ApprovedOrder order, int quantity) {
        return goodsReceiptService.create(new GoodsReceiptRequest(
                order.id(),
                null,
                List.of(new GoodsReceiptItemRequest(order.itemId(), quantity))
        ));
    }

    private ApprovedOrder createApprovedOrder(int quantity) {
        long productId = ThreadLocalRandom.current().nextLong(1_000_000, 1_000_000_000);
        PurchaseOrderResponse order = purchaseOrderService.create(new PurchaseOrderCreateRequest(
                1L,
                2L,
                List.of(new PurchaseOrderItemRequest(productId, quantity, new BigDecimal("10.00")))
        ));
        purchaseOrderService.submit(order.id());
        purchaseOrderService.approve(order.id());
        return new ApprovedOrder(order.id(), order.items().getFirst().id());
    }

    private static CorrelationData confirmed(OutboxEvent event) {
        CorrelationData correlationData = new CorrelationData(event.getEventId());
        correlationData.getFuture().complete(new CorrelationData.Confirm(true, null));
        return correlationData;
    }

    private record ApprovedOrder(long id, long itemId) {
    }
}
