package com.erp.procurement_service;

import com.erp.procurement_service.client.ReferenceDataClient;
import com.erp.procurement_service.dto.PurchaseOrderCreateRequest;
import com.erp.procurement_service.dto.PurchaseOrderResponse;
import com.erp.procurement_service.entity.PurchaseOrderStatus;
import com.erp.procurement_service.service.DocumentSequenceService;
import com.erp.procurement_service.service.PurchaseOrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Year;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PurchaseOrderSubmitConcurrencyTests {

    private static final String PURCHASE_ORDER = "PURCHASE_ORDER";

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private DocumentSequenceService documentSequenceService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private ReferenceDataClient referenceDataClient;

    @Test
    void concurrentSubmissionsForSameOrganizationReceiveUniqueNumbers() throws Exception {
        long organizationId = randomOrganizationId();
        int submissionCount = 8;
        List<Long> orderIds = new ArrayList<>();

        for (int i = 0; i < submissionCount; i++) {
            orderIds.add(createDraft(organizationId).id());
        }

        ExecutorService executor = Executors.newFixedThreadPool(submissionCount);
        CountDownLatch start = new CountDownLatch(1);

        try {
            List<Future<String>> submissions = orderIds.stream()
                    .map(orderId -> executor.submit(() -> {
                        start.await();
                        return purchaseOrderService.submit(orderId).orderNumber();
                    }))
                    .toList();

            start.countDown();

            Set<String> numbers = new HashSet<>();
            for (Future<String> submission : submissions) {
                numbers.add(submission.get(15, TimeUnit.SECONDS));
            }

            int year = Year.now().getValue();
            Set<String> expected = IntStream.rangeClosed(1, submissionCount)
                    .mapToObj(number -> String.format(Locale.ROOT, "PO-%d-%06d", year, number))
                    .collect(Collectors.toSet());

            assertThat(numbers).isEqualTo(expected);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentRollbackReleasesNumberForNextSuccessfulSubmission() throws Exception {
        long organizationId = randomOrganizationId();
        PurchaseOrderResponse order = createDraft(organizationId);
        int year = Year.now().getValue();

        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch releaseLock = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<?> failingSubmission = executor.submit(
                    () -> transactionTemplate.executeWithoutResult(status -> {
                        documentSequenceService.nextNumber(organizationId, PURCHASE_ORDER, year);
                        lockHeld.countDown();
                        try {
                            releaseLock.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException exception) {
                            Thread.currentThread().interrupt();
                        }
                        status.setRollbackOnly();
                    }));

            assertThat(lockHeld.await(5, TimeUnit.SECONDS)).isTrue();

            Future<PurchaseOrderResponse> successfulSubmission = executor.submit(
                    () -> purchaseOrderService.submit(order.id()));

            TimeUnit.MILLISECONDS.sleep(200);
            releaseLock.countDown();

            failingSubmission.get(5, TimeUnit.SECONDS);
            PurchaseOrderResponse submitted = successfulSubmission.get(10, TimeUnit.SECONDS);

            assertThat(submitted.orderNumber())
                    .isEqualTo(String.format(Locale.ROOT, "PO-%d-%06d", year, 1));
            assertThat(submitted.status()).isEqualTo(PurchaseOrderStatus.PENDING_APPROVAL);
        } finally {
            releaseLock.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void differentOrganizationSequencesDoNotBlockEachOther() throws Exception {
        long lockedOrganizationId = randomOrganizationId();
        long otherOrganizationId = randomOrganizationId();
        PurchaseOrderResponse otherOrder = createDraft(otherOrganizationId);
        int year = Year.now().getValue();

        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch releaseLock = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<?> lockHolder = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                documentSequenceService.nextNumber(lockedOrganizationId, PURCHASE_ORDER, year);
                lockHeld.countDown();
                try {
                    releaseLock.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }));

            assertThat(lockHeld.await(5, TimeUnit.SECONDS)).isTrue();

            Future<PurchaseOrderResponse> submission = executor.submit(
                    () -> purchaseOrderService.submit(otherOrder.id()));
            PurchaseOrderResponse submitted = submission.get(5, TimeUnit.SECONDS);

            releaseLock.countDown();
            lockHolder.get(5, TimeUnit.SECONDS);

            assertThat(submitted.orderNumber())
                    .isEqualTo(String.format(Locale.ROOT, "PO-%d-%06d", year, 1));
        } finally {
            releaseLock.countDown();
            executor.shutdownNow();
        }
    }

    private PurchaseOrderResponse createDraft(long organizationId) {
        return purchaseOrderService.create(new PurchaseOrderCreateRequest(
                organizationId,
                2L,
                List.of()
        ));
    }

    private static long randomOrganizationId() {
        return ThreadLocalRandom.current().nextLong(1_000_000, 1_000_000_000);
    }
}
