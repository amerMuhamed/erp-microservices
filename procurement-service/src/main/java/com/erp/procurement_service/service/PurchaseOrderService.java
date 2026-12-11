package com.erp.procurement_service.service;

import com.erp.procurement_service.dto.PageResponse;
import com.erp.procurement_service.dto.PurchaseOrderCreateRequest;
import com.erp.procurement_service.dto.PurchaseOrderItemRequest;
import com.erp.procurement_service.dto.PurchaseOrderItemUpdateRequest;
import com.erp.procurement_service.dto.PurchaseOrderResponse;
import com.erp.procurement_service.dto.PurchaseOrderUpdateRequest;
import org.springframework.data.domain.Pageable;

public interface PurchaseOrderService {

    PurchaseOrderResponse create(PurchaseOrderCreateRequest request);

    PurchaseOrderResponse findById(Long id);

    PageResponse<PurchaseOrderResponse> findAll(Pageable pageable);

    PurchaseOrderResponse update(Long id, PurchaseOrderUpdateRequest request);

    PurchaseOrderResponse addItem(Long id, PurchaseOrderItemRequest request);

    PurchaseOrderResponse updateItem(Long id, Long itemId, PurchaseOrderItemUpdateRequest request);

    PurchaseOrderResponse removeItem(Long id, Long itemId);

    PurchaseOrderResponse submit(Long id);

    PurchaseOrderResponse approve(Long id);

    PurchaseOrderResponse reject(Long id);
}
