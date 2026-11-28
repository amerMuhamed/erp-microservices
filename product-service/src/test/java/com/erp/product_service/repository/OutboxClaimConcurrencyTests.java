package com.erp.product_service.repository;

import com.erp.product_service.entity.OutboxEvent;
import com.erp.product_service.entity.OutboxStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "app.outbox.enabled=false")
class OutboxClaimConcurrencyTests {

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    private OutboxEvent event;

    @AfterEach
    void cleanUp() {
        if (event != null) {
            outboxEventRepository.deleteById(event.getId());
        }
    }

    @Test
    void concurrentClaimsOnlyOneSucceeds() throws Exception {
        String eventId = UUID.randomUUID().toString();
        event = outboxEventRepository.saveAndFlush(new OutboxEvent(
                eventId,
                "PRODUCT_CREATED",
                103L,
                "{\"eventId\":\"" + eventId + "\",\"productId\":103}"
        ));

        LocalDateTime now = LocalDateTime.now();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        Callable<Integer> claim = () -> {
            start.await(5, TimeUnit.SECONDS);
            return outboxEventRepository.claim(
                    event.getId(),
                    OutboxStatus.PENDING,
                    now,
                    now.plusMinutes(1)
            );
        };

        try {
            Future<Integer> first = executor.submit(claim);
            Future<Integer> second = executor.submit(claim);
            start.countDown();

            assertThat(List.of(
                    first.get(5, TimeUnit.SECONDS),
                    second.get(5, TimeUnit.SECONDS)
            )).containsExactlyInAnyOrder(0, 1);
        } finally {
            executor.shutdownNow();
        }
    }
}
