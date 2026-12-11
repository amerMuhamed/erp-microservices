package com.erp.procurement_service.service.impl;

import com.erp.procurement_service.dto.GoodsReceiptItemRequest;
import com.erp.procurement_service.dto.GoodsReceiptRequest;
import com.erp.procurement_service.dto.GoodsReceiptResponse;
import com.erp.procurement_service.entity.GoodsReceipt;
import com.erp.procurement_service.entity.GoodsReceiptItem;
import com.erp.procurement_service.entity.OutboxEvent;
import com.erp.procurement_service.entity.PurchaseOrder;
import com.erp.procurement_service.entity.PurchaseOrderItem;
import com.erp.procurement_service.entity.PurchaseOrderStatus;
import com.erp.procurement_service.event.GoodsReceiptCreatedEvent;
import com.erp.procurement_service.event.OutboxEventCommittedEvent;
import com.erp.procurement_service.exception.DuplicateReceiptNumberException;
import com.erp.procurement_service.exception.InvalidPurchaseOrderStateException;
import com.erp.procurement_service.exception.InvalidRequestException;
import com.erp.procurement_service.exception.OverReceiptException;
import com.erp.procurement_service.exception.PurchaseOrderItemNotFoundException;
import com.erp.procurement_service.exception.PurchaseOrderNotFoundException;
import com.erp.procurement_service.repository.GoodsReceiptRepository;
import com.erp.procurement_service.repository.OutboxEventRepository;
import com.erp.procurement_service.repository.PurchaseOrderItemRepository;
import com.erp.procurement_service.repository.PurchaseOrderRepository;
import com.erp.procurement_service.service.DocumentSequenceService;
import com.erp.procurement_service.service.GoodsReceiptService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.time.Year;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GoodsReceiptServiceImpl implements GoodsReceiptService {

    private static final String GOODS_RECEIPT_DOCUMENT_TYPE = "GOODS_RECEIPT";

    private final PurchaseOrderRepository purchaseOrderRepository;
    private final PurchaseOrderItemRepository purchaseOrderItemRepository;
    private final GoodsReceiptRepository goodsReceiptRepository;
    private final DocumentSequenceService documentSequenceService;
    private final OutboxEventRepository outboxEventRepository;
    private final JsonMapper jsonMapper;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    @Transactional
    public GoodsReceiptResponse create(GoodsReceiptRequest request) {
        PurchaseOrder order = purchaseOrderRepository.findByIdForUpdate(request.purchaseOrderId())
                .orElseThrow(() -> new PurchaseOrderNotFoundException(request.purchaseOrderId()));

        ensureReceivable(order);
        int fiscalYear = Year.now().getValue();

        long sequenceNumber = documentSequenceService.nextNumber(
                order.getOrganizationId(),
                GOODS_RECEIPT_DOCUMENT_TYPE,
                fiscalYear
        );
        String receiptNumber = String.format(
                Locale.ROOT,
                "GR-%d-%06d",
                fiscalYear,
                sequenceNumber
        );
        if (goodsReceiptRepository.existsByReceiptNumber(receiptNumber)) {
            throw new DuplicateReceiptNumberException(receiptNumber);
        }

        List<PurchaseOrderItem> orderItems =
                purchaseOrderItemRepository.findAllByPurchaseOrderIdForUpdate(order.getId());
        Map<Long, PurchaseOrderItem> itemsById = orderItems.stream()
                .collect(Collectors.toMap(PurchaseOrderItem::getId, Function.identity()));

        Set<Long> receivedItemIds = new HashSet<>();
        GoodsReceipt receipt = new GoodsReceipt(
                receiptNumber,
                order,
                request.receivedAt() == null ? LocalDateTime.now() : request.receivedAt()
        );

        for (GoodsReceiptItemRequest itemRequest : request.items()) {
            if (!receivedItemIds.add(itemRequest.purchaseOrderItemId())) {
                throw new InvalidRequestException(
                        "Purchase order item " + itemRequest.purchaseOrderItemId()
                                + " appears more than once in the receipt");
            }

            PurchaseOrderItem item = itemsById.get(itemRequest.purchaseOrderItemId());
            if (item == null) {
                throw new PurchaseOrderItemNotFoundException(
                        itemRequest.purchaseOrderItemId(), order.getId());
            }

            int receivedQuantity = itemRequest.receivedQuantity();
            if (receivedQuantity <= 0) {
                throw new InvalidRequestException("Received quantity must be positive");
            }

            int newReceivedQuantity = item.getReceivedQuantity() + receivedQuantity;
            if (newReceivedQuantity > item.getQuantity()) {
                throw new OverReceiptException(
                        "Cannot receive " + receivedQuantity + " of product " + item.getProductId()
                                + ": ordered " + item.getQuantity()
                                + ", already received " + item.getReceivedQuantity()
                                + ", remaining " + item.getRemainingQuantity());
            }

            item.setReceivedQuantity(newReceivedQuantity);
            receipt.addItem(new GoodsReceiptItem(item, receivedQuantity));
        }

        updateReceiptStatus(order, orderItems);
        goodsReceiptRepository.saveAndFlush(receipt);

        GoodsReceiptCreatedEvent event = GoodsReceiptCreatedEvent.of(
                receipt.getId(),
                order.getId(),
                order.getOrganizationId(),
                receipt.getReceivedAt().toInstant(ZoneOffset.UTC),
                receipt.getItems().stream()
                        .map(item -> new GoodsReceiptCreatedEvent.Item(
                                item.getPurchaseOrderItem().getProductId(),
                                item.getReceivedQuantity()
                        ))
                        .toList()
        );
        String payload = jsonMapper.writeValueAsString(event);
        OutboxEvent outboxEvent = outboxEventRepository.save(new OutboxEvent(
                event.eventId().toString(),
                event.eventType(),
                event.goodsReceiptId(),
                payload
        ));
        applicationEventPublisher.publishEvent(
                new OutboxEventCommittedEvent(outboxEvent.getEventId())
        );

        return GoodsReceiptResponse.from(receipt);
    }

    @Override
    public List<GoodsReceiptResponse> findByPurchaseOrderId(Long purchaseOrderId) {
        if (!purchaseOrderRepository.existsById(purchaseOrderId)) {
            throw new PurchaseOrderNotFoundException(purchaseOrderId);
        }

        return goodsReceiptRepository.findAllByPurchaseOrderIdOrderByIdAsc(purchaseOrderId).stream()
                .map(GoodsReceiptResponse::from)
                .toList();
    }

    private void ensureReceivable(PurchaseOrder order) {
        if (order.getStatus() != PurchaseOrderStatus.APPROVED
                && order.getStatus() != PurchaseOrderStatus.PARTIALLY_RECEIVED) {
            throw new InvalidPurchaseOrderStateException(
                    "Cannot receive goods for purchase order " + order.getId()
                            + " because its status is " + order.getStatus());
        }
    }

    private void updateReceiptStatus(PurchaseOrder order, List<PurchaseOrderItem> items) {
        boolean allReceived = items.stream()
                .allMatch(item -> item.getReceivedQuantity().equals(item.getQuantity()));
        boolean anyReceived = items.stream()
                .anyMatch(item -> item.getReceivedQuantity() > 0);

        if (!anyReceived) {
            return;
        }

        PurchaseOrderStatus targetStatus = allReceived
                ? PurchaseOrderStatus.FULLY_RECEIVED
                : PurchaseOrderStatus.PARTIALLY_RECEIVED;

        if (order.getStatus() != targetStatus) {
            if (!order.getStatus().canTransitionTo(targetStatus)) {
                throw new InvalidPurchaseOrderStateException(
                        "Cannot transition purchase order " + order.getId() + " from "
                                + order.getStatus() + " to " + targetStatus);
            }
            order.setStatus(targetStatus);
        }
    }
}
