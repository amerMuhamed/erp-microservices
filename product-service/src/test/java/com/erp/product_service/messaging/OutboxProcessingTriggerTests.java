package com.erp.product_service.messaging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OutboxProcessingTriggerTests {

    @Mock
    private OutboxPublisherWorker outboxPublisherWorker;

    @Test
    void invokesSharedWorkerProcessingLogic() {
        OutboxProcessingTrigger trigger = new OutboxProcessingTrigger(outboxPublisherWorker);

        trigger.trigger("event-1");

        verify(outboxPublisherWorker).publishPendingEvents();
    }

    @Test
    void doesNotPropagateWorkerFailures() {
        OutboxProcessingTrigger trigger = new OutboxProcessingTrigger(outboxPublisherWorker);
        willThrow(new IllegalStateException("database unavailable"))
                .given(outboxPublisherWorker).publishPendingEvents();

        assertThatCode(() -> trigger.trigger("event-1"))
                .doesNotThrowAnyException();
    }
}
