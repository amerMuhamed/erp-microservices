package com.erp.procurement_service.exception;

public class InvalidPurchaseOrderStateException extends RuntimeException {

    public InvalidPurchaseOrderStateException(String message) {
        super(message);
    }
}
