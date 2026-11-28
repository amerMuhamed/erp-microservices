package com.erp.product_service;

import com.erp.product_service.dto.ProductRequest;
import com.erp.product_service.dto.ProductResponse;
import com.erp.product_service.entity.OutboxEvent;
import com.erp.product_service.entity.OutboxStatus;
import com.erp.product_service.messaging.OutboxEventPublisher;
import com.erp.product_service.messaging.OutboxPublisherWorker;
import com.erp.product_service.repository.OutboxEventRepository;
import com.erp.product_service.repository.ProductRepository;
import com.erp.product_service.service.ProductService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringBootTest(properties = {
        "app.outbox.enabled=true",
        "app.outbox.publish-interval-ms=3600000"
})
class OutboxNotificationIntegrationTests {

    private static final String SUCCESS_SKU = "HYBRID-SUCCESS";
    private static final String ROLLBACK_SKU = "HYBRID-ROLLBACK";
    private static final String RECOVERY_SKU = "HYBRID-RECOVERY";

    @Autowired
    private ProductService productService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private OutboxPublisherWorker outboxPublisherWorker;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private OutboxEventPublisher outboxEventPublisher;

    private String directEventId;

    @AfterEach
    void cleanUp() {
        cleanUpProduct(SUCCESS_SKU);
        cleanUpProduct(ROLLBACK_SKU);
        cleanUpProduct(RECOVERY_SKU);

        if (directEventId != null) {
            outboxEventRepository.findAll().stream()
                    .filter(event -> directEventId.equals(event.getEventId()))
                    .forEach(outboxEventRepository::delete);
            directEventId = null;
        }
    }

    @Test
    void notificationAfterCommitTriggersAsyncPublishing() throws Exception {
        AtomicReference<String> publishingThread = new AtomicReference<>();
        given(outboxEventPublisher.publish(any(OutboxEvent.class)))
                .willAnswer(invocation -> {
                    publishingThread.set(Thread.currentThread().getName());
                    return confirmed(invocation.getArgument(0));
                });

        ProductResponse response = productService.create(request("Hybrid success", SUCCESS_SKU));
        OutboxEvent event = awaitOutboxForProduct(response.id());

        awaitStatus(event.getId(), OutboxStatus.PUBLISHED);

        verify(outboxEventPublisher).publish(any(OutboxEvent.class));
        assertThat(publishingThread.get()).startsWith("outbox-notify-");
    }

    @Test
    void rolledBackTransactionDoesNotTriggerNotification() throws Exception {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> transactionTemplate.execute(status -> {
            productService.create(request("Hybrid rollback", ROLLBACK_SKU));
            throw new IllegalStateException("force rollback");
        })).isInstanceOf(IllegalStateException.class);

        Thread.sleep(300);

        verifyNoInteractions(outboxEventPublisher);
        assertThat(productRepository.findBySku(ROLLBACK_SKU)).isEmpty();
    }

    @Test
    void scheduledPollingRecoversEventWhenNotificationPublishingFails() throws Exception {
        given(outboxEventPublisher.publish(any(OutboxEvent.class)))
                .willThrow(new IllegalStateException("broker unavailable"))
                .willAnswer(invocation -> confirmed(invocation.getArgument(0)));

        ProductResponse response = productService.create(request("Hybrid recovery", RECOVERY_SKU));
        OutboxEvent event = awaitOutboxForProduct(response.id());

        awaitCondition(
                () -> outboxEventRepository.findById(event.getId())
                        .map(current -> current.getAttempts() >= 1 && current.getLastError() != null)
                        .orElse(false),
                "notification-triggered publishing did not record a failure"
        );

        assertThat(outboxEventRepository.findById(event.getId()).orElseThrow().getStatus())
                .isEqualTo(OutboxStatus.PENDING);

        outboxPublisherWorker.publishPendingEvents();

        awaitStatus(event.getId(), OutboxStatus.PUBLISHED);
        verify(outboxEventPublisher, times(2)).publish(any(OutboxEvent.class));
    }

    @Test
    void scheduledPollingProcessesPendingEventWithoutNotification() throws Exception {
        given(outboxEventPublisher.publish(any(OutboxEvent.class)))
                .willAnswer(invocation -> confirmed(invocation.getArgument(0)));

        String eventId = UUID.randomUUID().toString();
        OutboxEvent event = outboxEventRepository.saveAndFlush(new OutboxEvent(
                eventId,
                "PRODUCT_CREATED",
                900001L,
                """
                        {"eventId":"%s","productId":900001,"eventType":"PRODUCT_CREATED"}
                        """.formatted(eventId).trim()
        ));
        directEventId = eventId;

        outboxPublisherWorker.publishPendingEvents();

        assertThat(outboxEventRepository.findById(event.getId()).orElseThrow().getStatus())
                .isEqualTo(OutboxStatus.PUBLISHED);
        verify(outboxEventPublisher, atLeastOnce()).publish(any(OutboxEvent.class));
    }

    private OutboxEvent awaitOutboxForProduct(Long productId) throws InterruptedException {
        awaitCondition(
                () -> outboxEventRepository.findAll().stream()
                        .anyMatch(event -> productId.equals(event.getAggregateId())),
                "outbox event was not persisted for product " + productId
        );
        return outboxEventRepository.findAll().stream()
                .filter(event -> productId.equals(event.getAggregateId()))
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

    private void awaitCondition(BooleanSupplier condition, String failureMessage) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError(failureMessage);
    }

    private void cleanUpProduct(String sku) {
        productRepository.findBySku(sku).ifPresent(product -> {
            outboxEventRepository.findAll().stream()
                    .filter(event -> product.getId().equals(event.getAggregateId()))
                    .forEach(outboxEventRepository::delete);
            productRepository.delete(product);
        });
    }

    private static ProductRequest request(String name, String sku) {
        return new ProductRequest(name, sku, null, new BigDecimal("9.99"));
    }

    private static CorrelationData confirmed(OutboxEvent event) {
        CorrelationData correlationData = new CorrelationData(event.getEventId());
        correlationData.getFuture().complete(new CorrelationData.Confirm(true, null));
        return correlationData;
    }
}
