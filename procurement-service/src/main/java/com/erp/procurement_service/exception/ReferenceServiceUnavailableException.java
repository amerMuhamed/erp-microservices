package com.erp.procurement_service.exception;

public class ReferenceServiceUnavailableException extends RuntimeException {

    public ReferenceServiceUnavailableException(String message) {
        super(message);
    }

    public ReferenceServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
