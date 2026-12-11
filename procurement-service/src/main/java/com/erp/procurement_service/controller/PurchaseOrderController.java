package com.erp.procurement_service.controller;

import com.erp.procurement_service.dto.PageResponse;
import com.erp.procurement_service.dto.PurchaseOrderCreateRequest;
import com.erp.procurement_service.dto.PurchaseOrderItemRequest;
import com.erp.procurement_service.dto.PurchaseOrderItemUpdateRequest;
import com.erp.procurement_service.dto.PurchaseOrderResponse;
import com.erp.procurement_service.dto.PurchaseOrderUpdateRequest;
import com.erp.procurement_service.service.PurchaseOrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/purchase-orders")
public class PurchaseOrderController {

    private final PurchaseOrderService purchaseOrderService;

    @PostMapping
    public ResponseEntity<PurchaseOrderResponse> create(
            @Valid @RequestBody PurchaseOrderCreateRequest request
    ) {
        PurchaseOrderResponse created = purchaseOrderService.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    public ResponseEntity<PageResponse<PurchaseOrderResponse>> findAll(
            @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.ASC) Pageable pageable
    ) {
        return ResponseEntity.ok(purchaseOrderService.findAll(pageable));
    }

    @GetMapping("/{id}")
    public ResponseEntity<PurchaseOrderResponse> findById(@PathVariable Long id) {
        return ResponseEntity.ok(purchaseOrderService.findById(id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<PurchaseOrderResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody PurchaseOrderUpdateRequest request
    ) {
        return ResponseEntity.ok(purchaseOrderService.update(id, request));
    }

    @PostMapping("/{id}/items")
    public ResponseEntity<PurchaseOrderResponse> addItem(
            @PathVariable Long id,
            @Valid @RequestBody PurchaseOrderItemRequest request
    ) {
        return ResponseEntity.ok(purchaseOrderService.addItem(id, request));
    }

    @PutMapping("/{id}/items/{itemId}")
    public ResponseEntity<PurchaseOrderResponse> updateItem(
            @PathVariable Long id,
            @PathVariable Long itemId,
            @Valid @RequestBody PurchaseOrderItemUpdateRequest request
    ) {
        return ResponseEntity.ok(purchaseOrderService.updateItem(id, itemId, request));
    }

    @DeleteMapping("/{id}/items/{itemId}")
    public ResponseEntity<PurchaseOrderResponse> removeItem(
            @PathVariable Long id,
            @PathVariable Long itemId
    ) {
        return ResponseEntity.ok(purchaseOrderService.removeItem(id, itemId));
    }

    @PostMapping("/{id}/submit")
    public ResponseEntity<PurchaseOrderResponse> submit(@PathVariable Long id) {
        return ResponseEntity.ok(purchaseOrderService.submit(id));
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<PurchaseOrderResponse> approve(@PathVariable Long id) {
        return ResponseEntity.ok(purchaseOrderService.approve(id));
    }

    @PostMapping("/{id}/reject")
    public ResponseEntity<PurchaseOrderResponse> reject(@PathVariable Long id) {
        return ResponseEntity.ok(purchaseOrderService.reject(id));
    }
}
