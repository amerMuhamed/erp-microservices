package com.erp.procurement_service.messaging;

import com.erp.procurement_service.event.OutboxEventCommittedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@ConditionalOnProperty(name = "app.outbox.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxEventNotificationListener {

    private static final Logger log = LoggerFactory.getLogger(OutboxEventNotificationListener.class);

    private final OutboxProcessingTrigger outboxProcessingTrigger;

    public OutboxEventNotificationListener(OutboxProcessingTrigger outboxProcessingTrigger) {
        this.outboxProcessingTrigger = outboxProcessingTrigger;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOutboxEventCommitted(OutboxEventCommittedEvent event) {
        try {
            outboxProcessingTrigger.trigger(event.eventId());
        } catch (RuntimeException ex) {
            log.warn(
                    "Failed to schedule outbox processing for event {}; scheduled polling will recover it",
                    event.eventId(),
                    ex
            );
        }
    }
}
