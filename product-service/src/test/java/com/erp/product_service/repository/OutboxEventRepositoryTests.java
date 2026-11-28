package com.erp.product_service.repository;

import com.erp.product_service.entity.OutboxEvent;
import com.erp.product_service.entity.OutboxStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "app.outbox.enabled=false")
@Transactional
class OutboxEventRepositoryTests {

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Test
    void claimsOnlyOnceAndMarksEventPublished() {
        OutboxEvent event = pendingEvent(101L);
        LocalDateTime now = LocalDateTime.now();

        assertThat(outboxEventRepository.findPending(
                OutboxStatus.PENDING, now, PageRequest.of(0, 100)
        )).extracting(OutboxEvent::getId).contains(event.getId());

        assertThat(outboxEventRepository.claim(
                event.getId(), OutboxStatus.PENDING, now, now.plusMinutes(1)
        )).isEqualTo(1);
        assertThat(outboxEventRepository.claim(
                event.getId(), OutboxStatus.PENDING, now, now.plusMinutes(1)
        )).isZero();

        OutboxEvent claimed = outboxEventRepository.findById(event.getId()).orElseThrow();
        assertThat(claimed.getAttempts()).isEqualTo(1);
        assertThat(claimed.getLockedUntil()).isAfter(now);
        assertThat(claimed.getStatus()).isEqualTo(OutboxStatus.PENDING);

        assertThat(outboxEventRepository.findPending(
                OutboxStatus.PENDING, now, PageRequest.of(0, 100)
        )).extracting(OutboxEvent::getId).doesNotContain(event.getId());

        assertThat(outboxEventRepository.markPublished(
                event.getId(), OutboxStatus.PUBLISHED, OutboxStatus.PENDING, now.plusSeconds(1)
        )).isEqualTo(1);

        OutboxEvent published = outboxEventRepository.findById(event.getId()).orElseThrow();
        assertThat(published.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(published.getPublishedAt()).isNotNull();
        assertThat(published.getLockedUntil()).isNull();
        assertThat(published.getLastError()).isNull();
    }

    @Test
    void failedEventRemainsPendingAndBecomesEligibleAgain() {
        OutboxEvent event = pendingEvent(102L);
        LocalDateTime now = LocalDateTime.now();

        assertThat(outboxEventRepository.claim(
                event.getId(), OutboxStatus.PENDING, now, now.plusMinutes(1)
        )).isEqualTo(1);
        assertThat(outboxEventRepository.markFailed(
                event.getId(), OutboxStatus.PENDING, "connection refused"
        )).isEqualTo(1);

        OutboxEvent failed = outboxEventRepository.findById(event.getId()).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(failed.getAttempts()).isEqualTo(1);
        assertThat(failed.getLastError()).isEqualTo("connection refused");
        assertThat(failed.getPublishedAt()).isNull();
        assertThat(failed.getLockedUntil()).isNull();

        assertThat(outboxEventRepository.findPending(
                OutboxStatus.PENDING, now.plusSeconds(1), PageRequest.of(0, 100)
        )).extracting(OutboxEvent::getId).contains(event.getId());
    }

    private OutboxEvent pendingEvent(long productId) {
        String eventId = UUID.randomUUID().toString();
        OutboxEvent event = new OutboxEvent(
                eventId,
                "PRODUCT_CREATED",
                productId,
                "{\"eventId\":\"" + eventId + "\",\"productId\":" + productId + "}"
        );
        return outboxEventRepository.saveAndFlush(event);
    }
}
