package com.erp.product_service.messaging;

import com.erp.product_service.event.OutboxEventCommittedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OutboxEventNotificationListenerTests {

    @Mock
    private OutboxProcessingTrigger outboxProcessingTrigger;

    @Test
    void triggersAsynchronousProcessingForCommittedEvent() {
        OutboxEventNotificationListener listener =
                new OutboxEventNotificationListener(outboxProcessingTrigger);

        listener.onOutboxEventCommitted(new OutboxEventCommittedEvent("event-1"));

        verify(outboxProcessingTrigger).trigger("event-1");
    }

    @Test
    void doesNotPropagateNotificationSchedulingFailures() {
        OutboxEventNotificationListener listener =
                new OutboxEventNotificationListener(outboxProcessingTrigger);
        willThrow(new IllegalStateException("executor rejected task"))
                .given(outboxProcessingTrigger).trigger("event-1");

        assertThatCode(() -> listener.onOutboxEventCommitted(new OutboxEventCommittedEvent("event-1")))
                .doesNotThrowAnyException();
    }
}
