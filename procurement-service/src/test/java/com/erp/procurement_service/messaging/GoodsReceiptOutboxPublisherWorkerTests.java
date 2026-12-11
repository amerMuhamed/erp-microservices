package com.erp.procurement_service.messaging;

import com.erp.procurement_service.entity.OutboxEvent;
import com.erp.procurement_service.entity.OutboxStatus;
import com.erp.procurement_service.repository.OutboxEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class GoodsReceiptOutboxPublisherWorkerTests {

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private OutboxEventPublisher outboxEventPublisher;

    private OutboxPublisherWorker worker;

    @BeforeEach
    void setUp() {
        worker = new OutboxPublisherWorker(
                outboxEventRepository,
                outboxEventPublisher,
                10,
                50,
                30_000
        );
    }

    @Test
    void marksEventPublishedOnlyAfterPositiveConfirmWithoutReturn() {
        OutboxEvent event = event(7L);
        givenPending(event);
        given(outboxEventPublisher.publish(event)).willReturn(confirmed(event));

        worker.publishPendingEvents();

        verify(outboxEventRepository).markPublished(
                any(),
                eq(OutboxStatus.PUBLISHED),
                eq(OutboxStatus.PENDING),
                any(LocalDateTime.class)
        );
        verify(outboxEventRepository, never()).markFailed(any(), any(), any());
    }

    @Test
    void keepsEventPendingWhenBrokerRejectsPublish() {
        OutboxEvent event = event(7L);
        givenPending(event);
        CorrelationData correlationData = new CorrelationData(event.getEventId());
        correlationData.getFuture().complete(
                new CorrelationData.Confirm(false, "broker nack")
        );
        given(outboxEventPublisher.publish(event)).willReturn(correlationData);

        worker.publishPendingEvents();

        verify(outboxEventRepository).markFailed(
                any(),
                eq(OutboxStatus.PENDING),
                argThat(error -> error.contains("Broker rejected publish"))
        );
        verify(outboxEventRepository, never()).markPublished(any(), any(), any(), any());
    }

    @Test
    void retriesPreserveOriginalEventId() {
        OutboxEvent event = event(7L);
        given(outboxEventRepository.findPending(
                eq(OutboxStatus.PENDING),
                any(LocalDateTime.class),
                any(Pageable.class)
        )).willReturn(List.of(event), List.of(event));
        given(outboxEventRepository.claim(any(), eq(OutboxStatus.PENDING), any(), any()))
                .willReturn(1);
        given(outboxEventPublisher.publish(any()))
                .willThrow(new IllegalStateException("temporary failure"))
                .willReturn(confirmed(event));

        worker.publishPendingEvents();
        worker.publishPendingEvents();

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventPublisher, times(2)).publish(captor.capture());
        assertThat(captor.getAllValues())
                .allSatisfy(published ->
                        assertThat(published.getEventId()).isEqualTo(event.getEventId()));
        verify(outboxEventRepository).markFailed(
                any(),
                eq(OutboxStatus.PENDING),
                argThat(error -> error.contains("temporary failure"))
        );
        verify(outboxEventRepository).markPublished(
                any(),
                eq(OutboxStatus.PUBLISHED),
                eq(OutboxStatus.PENDING),
                any(LocalDateTime.class)
        );
    }

    private void givenPending(OutboxEvent event) {
        given(outboxEventRepository.findPending(
                eq(OutboxStatus.PENDING),
                any(LocalDateTime.class),
                any(Pageable.class)
        )).willReturn(List.of(event));
        given(outboxEventRepository.claim(any(), eq(OutboxStatus.PENDING), any(), any()))
                .willReturn(1);
    }

    private static CorrelationData confirmed(OutboxEvent event) {
        CorrelationData correlationData = new CorrelationData(event.getEventId());
        correlationData.getFuture().complete(new CorrelationData.Confirm(true, null));
        return correlationData;
    }

    private static OutboxEvent event(long goodsReceiptId) {
        String eventId = UUID.randomUUID().toString();
        String payload = """
                {"eventId":"%s","goodsReceiptId":%d,"purchaseOrderId":3,"organizationId":1,
                 "eventType":"GOODS_RECEIPT_CREATED","receivedAt":"2026-12-11T10:15:30Z",
                 "items":[{"productId":101,"receivedQuantity":5}]}
                """.formatted(eventId, goodsReceiptId).trim();
        return new OutboxEvent(eventId, "GOODS_RECEIPT_CREATED", goodsReceiptId, payload);
    }
}
