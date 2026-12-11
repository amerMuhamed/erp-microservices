package com.erp.procurement_service.service.impl;

import com.erp.procurement_service.client.ReferenceDataClient;
import com.erp.procurement_service.dto.PageResponse;
import com.erp.procurement_service.dto.PurchaseOrderCreateRequest;
import com.erp.procurement_service.dto.PurchaseOrderItemRequest;
import com.erp.procurement_service.dto.PurchaseOrderItemUpdateRequest;
import com.erp.procurement_service.dto.PurchaseOrderResponse;
import com.erp.procurement_service.dto.PurchaseOrderUpdateRequest;
import com.erp.procurement_service.entity.PurchaseOrder;
import com.erp.procurement_service.entity.PurchaseOrderItem;
import com.erp.procurement_service.entity.PurchaseOrderStatus;
import com.erp.procurement_service.exception.InvalidPurchaseOrderStateException;
import com.erp.procurement_service.exception.InvalidRequestException;
import com.erp.procurement_service.exception.PurchaseOrderItemNotFoundException;
import com.erp.procurement_service.exception.PurchaseOrderNotFoundException;
import com.erp.procurement_service.repository.PurchaseOrderRepository;
import com.erp.procurement_service.service.DocumentSequenceService;
import com.erp.procurement_service.service.PurchaseOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Year;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PurchaseOrderServiceImpl implements PurchaseOrderService {

    private static final String PURCHASE_ORDER_DOCUMENT_TYPE = "PURCHASE_ORDER";

    private final PurchaseOrderRepository purchaseOrderRepository;
    private final ReferenceDataClient referenceDataClient;
    private final DocumentSequenceService documentSequenceService;

    @Override
    @Transactional
    public PurchaseOrderResponse create(PurchaseOrderCreateRequest request) {
        referenceDataClient.validateOrganization(request.organizationId());
        referenceDataClient.validateSupplier(request.supplierId(), request.organizationId());

        PurchaseOrder order = new PurchaseOrder(
                request.organizationId(),
                request.supplierId()
        );

        if (request.items() != null) {
            for (PurchaseOrderItemRequest itemRequest : request.items()) {
                order.addItem(createItem(itemRequest));
            }
        }

        recalculateTotal(order);
        return PurchaseOrderResponse.from(purchaseOrderRepository.saveAndFlush(order));
    }

    @Override
    public PurchaseOrderResponse findById(Long id) {
        return PurchaseOrderResponse.from(getWithItemsOrThrow(id));
    }

    @Override
    public PageResponse<PurchaseOrderResponse> findAll(Pageable pageable) {
        Pageable effectivePageable = pageable == null
                ? PageRequest.of(0, 20, Sort.by(Sort.Direction.ASC, "id"))
                : pageable;

        return PageResponse.from(
                purchaseOrderRepository.findAll(effectivePageable)
                        .map(PurchaseOrderResponse::from)
        );
    }

    @Override
    @Transactional
    public PurchaseOrderResponse update(Long id, PurchaseOrderUpdateRequest request) {
        PurchaseOrder order = getForUpdateOrThrow(id);
        ensureDraft(order, "update");

        referenceDataClient.validateOrganization(request.organizationId());
        referenceDataClient.validateSupplier(request.supplierId(), request.organizationId());

        order.setOrganizationId(request.organizationId());
        order.setSupplierId(request.supplierId());

        return PurchaseOrderResponse.from(purchaseOrderRepository.saveAndFlush(order));
    }

    @Override
    @Transactional
    public PurchaseOrderResponse addItem(Long id, PurchaseOrderItemRequest request) {
        PurchaseOrder order = getForUpdateOrThrow(id);
        ensureDraft(order, "add items to");

        order.addItem(createItem(request));
        recalculateTotal(order);

        return PurchaseOrderResponse.from(purchaseOrderRepository.saveAndFlush(order));
    }

    @Override
    @Transactional
    public PurchaseOrderResponse updateItem(Long id, Long itemId, PurchaseOrderItemUpdateRequest request) {
        PurchaseOrder order = getForUpdateOrThrow(id);
        ensureDraft(order, "update items on");

        PurchaseOrderItem item = findItem(order, itemId);
        validateItemValues(request.quantity(), request.unitPrice());
        item.setQuantity(request.quantity());
        item.setUnitPrice(request.unitPrice());
        recalculateTotal(order);

        return PurchaseOrderResponse.from(purchaseOrderRepository.saveAndFlush(order));
    }

    @Override
    @Transactional
    public PurchaseOrderResponse removeItem(Long id, Long itemId) {
        PurchaseOrder order = getForUpdateOrThrow(id);
        ensureDraft(order, "remove items from");

        PurchaseOrderItem item = findItem(order, itemId);
        order.removeItem(item);
        recalculateTotal(order);

        return PurchaseOrderResponse.from(purchaseOrderRepository.saveAndFlush(order));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PurchaseOrderResponse submit(Long id) {
        PurchaseOrder order = getForUpdateOrThrow(id);
        ensureDraft(order, "submit");

        int fiscalYear = Year.now().getValue();
        long sequenceNumber = documentSequenceService.nextNumber(
                order.getOrganizationId(), PURCHASE_ORDER_DOCUMENT_TYPE, fiscalYear);

        order.setOrderNumber(formatOrderNumber(fiscalYear, sequenceNumber));
        order.setStatus(PurchaseOrderStatus.PENDING_APPROVAL);

        return PurchaseOrderResponse.from(purchaseOrderRepository.saveAndFlush(order));
    }

    @Override
    @Transactional
    public PurchaseOrderResponse approve(Long id) {
        return transition(id, PurchaseOrderStatus.APPROVED);
    }

    @Override
    @Transactional
    public PurchaseOrderResponse reject(Long id) {
        return transition(id, PurchaseOrderStatus.REJECTED);
    }

    private PurchaseOrderResponse transition(Long id, PurchaseOrderStatus targetStatus) {
        PurchaseOrder order = getForUpdateOrThrow(id);
        if (!order.getStatus().canTransitionTo(targetStatus)) {
            throw new InvalidPurchaseOrderStateException(
                    "Cannot transition purchase order " + id + " from "
                            + order.getStatus() + " to " + targetStatus);
        }

        order.setStatus(targetStatus);
        return PurchaseOrderResponse.from(purchaseOrderRepository.saveAndFlush(order));
    }

    private PurchaseOrderItem createItem(PurchaseOrderItemRequest request) {
        validateItemValues(request.quantity(), request.unitPrice());
        referenceDataClient.validateProduct(request.productId());
        return new PurchaseOrderItem(request.productId(), request.quantity(), request.unitPrice());
    }

    private void validateItemValues(Integer quantity, BigDecimal unitPrice) {
        if (quantity == null || quantity <= 0) {
            throw new InvalidRequestException("Quantity must be positive");
        }
        if (unitPrice == null || unitPrice.signum() < 0) {
            throw new InvalidRequestException("Unit price must not be negative");
        }
    }

    private void recalculateTotal(PurchaseOrder order) {
        BigDecimal total = order.getItems().stream()
                .map(item -> item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        order.setTotalAmount(total);
    }

    private static String formatOrderNumber(int fiscalYear, long sequenceNumber) {
        return String.format(Locale.ROOT, "PO-%d-%06d", fiscalYear, sequenceNumber);
    }

    private void ensureDraft(PurchaseOrder order, String action) {
        if (order.getStatus() != PurchaseOrderStatus.DRAFT) {
            throw new InvalidPurchaseOrderStateException(
                    "Cannot " + action + " purchase order " + order.getId()
                            + " because its status is " + order.getStatus());
        }
    }

    private PurchaseOrder getWithItemsOrThrow(Long id) {
        return purchaseOrderRepository.findWithItemsById(id)
                .orElseThrow(() -> new PurchaseOrderNotFoundException(id));
    }

    private PurchaseOrder getForUpdateOrThrow(Long id) {
        return purchaseOrderRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new PurchaseOrderNotFoundException(id));
    }

    private PurchaseOrderItem findItem(PurchaseOrder order, Long itemId) {
        List<PurchaseOrderItem> items = order.getItems();
        return items.stream()
                .filter(item -> itemId.equals(item.getId()))
                .findFirst()
                .orElseThrow(() -> new PurchaseOrderItemNotFoundException(itemId, order.getId()));
    }
}
