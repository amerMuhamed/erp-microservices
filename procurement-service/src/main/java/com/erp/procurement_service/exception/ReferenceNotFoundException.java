package com.erp.procurement_service.exception;

public class ReferenceNotFoundException extends RuntimeException {

    public ReferenceNotFoundException(String resource, Long id) {
        super(resource + " not found with id: " + id);
    }
}
