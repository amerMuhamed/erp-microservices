package com.erp.product_service.messaging;

import com.erp.product_service.config.RabbitConfig;
import com.erp.product_service.entity.OutboxEvent;
import com.erp.product_service.entity.OutboxStatus;
import com.erp.product_service.repository.OutboxEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class OutboxPublisherWorkerTests {

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private OutboxEventPublisher outboxEventPublisher;

    private OutboxPublisherWorker worker;

    @BeforeEach
    void setUp() {
        worker = new OutboxPublisherWorker(outboxEventRepository, outboxEventPublisher, 10, 50, 30_000);
    }

    @Test
    void marksEventPublishedOnlyAfterPositiveConfirmWithoutReturn() {
        OutboxEvent event = event(42L);
        givenPending(event);
        CorrelationData correlationData = new CorrelationData(event.getEventId());
        correlationData.getFuture().complete(new CorrelationData.Confirm(true, null));
        given(outboxEventPublisher.publish(event)).willReturn(correlationData);

        worker.publishPendingEvents();

        verify(outboxEventRepository).markPublished(
                any(),
                eq(OutboxStatus.PUBLISHED),
                eq(OutboxStatus.PENDING),
                any(LocalDateTime.class)
        );
        verify(outboxEventRepository, never()).markFailed(any(), any(), anyString());
    }

    @Test
    void keepsEventPendingWhenBrokerRejectsPublish() {
        OutboxEvent event = event(42L);
        givenPending(event);
        CorrelationData correlationData = new CorrelationData(event.getEventId());
        correlationData.getFuture().complete(new CorrelationData.Confirm(false, "broker nack"));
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
    void keepsEventPendingWhenMessageIsReturnedAsUnroutable() {
        OutboxEvent event = event(42L);
        givenPending(event);
        CorrelationData correlationData = new CorrelationData(event.getEventId());
        correlationData.setReturned(new ReturnedMessage(
                new Message(new byte[0]),
                312,
                "NO_ROUTE",
                RabbitConfig.EVENTS_EXCHANGE,
                RabbitConfig.PRODUCT_CREATED_ROUTING_KEY
        ));
        correlationData.getFuture().complete(new CorrelationData.Confirm(true, null));
        given(outboxEventPublisher.publish(event)).willReturn(correlationData);

        worker.publishPendingEvents();

        verify(outboxEventRepository).markFailed(
                any(),
                eq(OutboxStatus.PENDING),
                argThat(error -> error.contains("unroutable"))
        );
        verify(outboxEventRepository, never()).markPublished(any(), any(), any(), any());
    }

    @Test
    void keepsEventPendingWhenConfirmTimesOut() {
        OutboxEvent event = event(42L);
        givenPending(event);
        given(outboxEventPublisher.publish(event)).willReturn(new CorrelationData(event.getEventId()));

        worker.publishPendingEvents();

        verify(outboxEventRepository).markFailed(
                any(),
                eq(OutboxStatus.PENDING),
                argThat(error -> error.contains("timed out"))
        );
        verify(outboxEventRepository, never()).markPublished(any(), any(), any(), any());
    }

    @Test
    void keepsEventPendingWhenRabbitPublishThrows() {
        OutboxEvent event = event(42L);
        givenPending(event);
        given(outboxEventPublisher.publish(event)).willThrow(new IllegalStateException("connection refused"));

        worker.publishPendingEvents();

        verify(outboxEventRepository).markFailed(
                any(),
                eq(OutboxStatus.PENDING),
                argThat(error -> error.contains("connection refused"))
        );
        verify(outboxEventRepository, never()).markPublished(any(), any(), any(), any());
    }

    @Test
    void processesRemainingEventsWhenOneEventFails() {
        OutboxEvent failing = event(1L);
        OutboxEvent succeeding = event(2L);
        given(outboxEventRepository.findPending(
                eq(OutboxStatus.PENDING),
                any(LocalDateTime.class),
                any(Pageable.class)
        )).willReturn(List.of(failing, succeeding));
        given(outboxEventRepository.claim(any(), eq(OutboxStatus.PENDING), any(), any())).willReturn(1);
        given(outboxEventPublisher.publish(failing)).willThrow(new IllegalStateException("connection refused"));
        CorrelationData correlationData = new CorrelationData(succeeding.getEventId());
        correlationData.getFuture().complete(new CorrelationData.Confirm(true, null));
        given(outboxEventPublisher.publish(succeeding)).willReturn(correlationData);

        worker.publishPendingEvents();

        verify(outboxEventRepository).markFailed(
                any(),
                eq(OutboxStatus.PENDING),
                argThat(error -> error.contains("connection refused"))
        );
        verify(outboxEventRepository).markPublished(
                any(),
                eq(OutboxStatus.PUBLISHED),
                eq(OutboxStatus.PENDING),
                any(LocalDateTime.class)
        );
        verify(outboxEventPublisher, times(2)).publish(any());
    }

    @Test
    void skipsEventClaimedByAnotherWorker() {
        OutboxEvent event = event(42L);
        given(outboxEventRepository.findPending(
                eq(OutboxStatus.PENDING),
                any(LocalDateTime.class),
                any(Pageable.class)
        )).willReturn(List.of(event));
        given(outboxEventRepository.claim(any(), eq(OutboxStatus.PENDING), any(), any())).willReturn(0);

        worker.publishPendingEvents();

        verifyNoInteractions(outboxEventPublisher);
        verify(outboxEventRepository, never()).markPublished(any(), any(), any(), any());
    }

    @Test
    void retriesPreserveOriginalEventId() {
        OutboxEvent event = event(42L);
        given(outboxEventRepository.findPending(
                eq(OutboxStatus.PENDING),
                any(LocalDateTime.class),
                any(Pageable.class)
        )).willReturn(List.of(event), List.of(event));
        given(outboxEventRepository.claim(any(), eq(OutboxStatus.PENDING), any(), any())).willReturn(1);
        CorrelationData correlationData = new CorrelationData(event.getEventId());
        correlationData.getFuture().complete(new CorrelationData.Confirm(true, null));
        given(outboxEventPublisher.publish(any()))
                .willThrow(new IllegalStateException("temporary failure"))
                .willReturn(correlationData);

        worker.publishPendingEvents();
        worker.publishPendingEvents();

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventPublisher, times(2)).publish(captor.capture());
        assertThat(captor.getAllValues())
                .allSatisfy(published -> assertThat(published.getEventId()).isEqualTo(event.getEventId()));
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
        given(outboxEventRepository.claim(any(), eq(OutboxStatus.PENDING), any(), any())).willReturn(1);
    }

    private static OutboxEvent event(long productId) {
        String eventId = UUID.randomUUID().toString();
        String payload = """
                {"eventId":"%s","productId":%d,"eventType":"PRODUCT_CREATED","occurredAt":"2026-11-07T10:15:30Z"}
                """.formatted(eventId, productId).trim();
        return new OutboxEvent(eventId, "PRODUCT_CREATED", productId, payload);
    }
}
