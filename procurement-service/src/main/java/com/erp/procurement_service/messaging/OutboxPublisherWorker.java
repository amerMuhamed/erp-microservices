package com.erp.procurement_service.messaging;

import com.erp.procurement_service.entity.OutboxEvent;
import com.erp.procurement_service.entity.OutboxStatus;
import com.erp.procurement_service.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
@ConditionalOnProperty(name = "app.outbox.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublisherWorker {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisherWorker.class);
    private static final int MAX_ERROR_LENGTH = 1000;

    private final OutboxEventRepository outboxEventRepository;
    private final OutboxEventPublisher outboxEventPublisher;
    private final int batchSize;
    private final long confirmTimeoutMillis;
    private final long claimLeaseMillis;

    public OutboxPublisherWorker(
            OutboxEventRepository outboxEventRepository,
            OutboxEventPublisher outboxEventPublisher,
            @Value("${app.outbox.batch-size:50}") int batchSize,
            @Value("${app.outbox.confirm-timeout-ms:5000}") long confirmTimeoutMillis,
            @Value("${app.outbox.claim-lease-ms:30000}") long claimLeaseMillis
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.outboxEventPublisher = outboxEventPublisher;
        this.batchSize = batchSize;
        this.confirmTimeoutMillis = confirmTimeoutMillis;
        this.claimLeaseMillis = claimLeaseMillis;
    }

    @Scheduled(fixedDelayString = "${app.outbox.publish-interval-ms:5000}")
    public void publishPendingEvents() {
        List<OutboxEvent> events;
        try {
            events = outboxEventRepository.findPending(
                    OutboxStatus.PENDING,
                    LocalDateTime.now(),
                    PageRequest.of(0, batchSize)
            );
        } catch (RuntimeException ex) {
            log.error("Failed to load pending outbox events", ex);
            return;
        }

        for (OutboxEvent event : events) {
            try {
                publish(event);
            } catch (RuntimeException ex) {
                log.error("Unexpected failure while processing outbox event {}", event.getEventId(), ex);
            }
        }
    }

    private void publish(OutboxEvent event) {
        LocalDateTime now = LocalDateTime.now();
        int claimed = outboxEventRepository.claim(
                event.getId(),
                OutboxStatus.PENDING,
                now,
                now.plusNanos(TimeUnit.MILLISECONDS.toNanos(claimLeaseMillis))
        );
        if (claimed == 0) {
            return;
        }

        try {
            CorrelationData correlationData = outboxEventPublisher.publish(event);
            CorrelationData.Confirm confirm = correlationData.getFuture()
                    .get(confirmTimeoutMillis, TimeUnit.MILLISECONDS);
            ReturnedMessage returned = correlationData.getReturned();

            if (!confirm.ack()) {
                recordFailure(event, "Broker rejected publish: " + nullSafe(confirm.reason()));
            } else if (returned != null) {
                recordFailure(
                        event,
                        "Message was returned as unroutable: "
                                + returned.getReplyCode() + " " + returned.getReplyText()
                );
            } else {
                outboxEventRepository.markPublished(
                        event.getId(),
                        OutboxStatus.PUBLISHED,
                        OutboxStatus.PENDING,
                        LocalDateTime.now()
                );
                log.info(
                        "Published outbox event {} for aggregate {}",
                        event.getEventId(),
                        event.getAggregateId()
                );
            }
        } catch (TimeoutException ex) {
            recordFailure(event, "Publisher confirm timed out after " + confirmTimeoutMillis + " ms");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            recordFailure(event, "Interrupted while waiting for publisher confirm");
        } catch (ExecutionException ex) {
            recordFailure(event, "Publisher confirm failed: " + rootMessage(ex));
        } catch (RuntimeException ex) {
            recordFailure(event, "Publish failed: " + rootMessage(ex));
        }
    }

    private void recordFailure(OutboxEvent event, String error) {
        String message = truncate(error);
        try {
            outboxEventRepository.markFailed(event.getId(), OutboxStatus.PENDING, message);
        } catch (RuntimeException ex) {
            log.error("Failed to record outbox failure for event {}", event.getEventId(), ex);
        }
        log.warn(
                "Outbox event {} for aggregate {} remains PENDING: {}",
                event.getEventId(),
                event.getAggregateId(),
                message
        );
    }

    private static String rootMessage(Throwable throwable) {
        Throwable root = throwable;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getMessage() == null ? root.getClass().getName() : root.getMessage();
    }

    private static String nullSafe(String value) {
        return value == null ? "unknown reason" : value;
    }

    private static String truncate(String value) {
        return value.length() <= MAX_ERROR_LENGTH ? value : value.substring(0, MAX_ERROR_LENGTH);
    }
}
