package com.erp.procurement_service.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.outbox.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxProcessingTrigger {

    private static final Logger log = LoggerFactory.getLogger(OutboxProcessingTrigger.class);

    private final OutboxPublisherWorker outboxPublisherWorker;

    public OutboxProcessingTrigger(OutboxPublisherWorker outboxPublisherWorker) {
        this.outboxPublisherWorker = outboxPublisherWorker;
    }

    @Async("outboxTaskExecutor")
    public void trigger(String eventId) {
        try {
            outboxPublisherWorker.publishPendingEvents();
        } catch (RuntimeException ex) {
            log.error(
                    "Asynchronous outbox processing failed for event {}; scheduled polling will recover it",
                    eventId,
                    ex
            );
        }
    }
}
