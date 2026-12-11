package com.erp.procurement_service.exception;

public class PurchaseOrderItemNotFoundException extends RuntimeException {

    public PurchaseOrderItemNotFoundException(Long itemId, Long purchaseOrderId) {
        super("Purchase order item " + itemId + " was not found on purchase order " + purchaseOrderId);
    }
}
