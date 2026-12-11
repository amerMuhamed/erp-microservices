package com.erp.procurement_service.client;

import com.erp.procurement_service.exception.ReferenceNotFoundException;
import com.erp.procurement_service.exception.ReferenceServiceResponseException;
import com.erp.procurement_service.exception.ReferenceServiceUnavailableException;
import com.erp.procurement_service.exception.SupplierOrganizationMismatchException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;

@Component
public class ReferenceDataClient {

    private static final Logger log = LoggerFactory.getLogger(ReferenceDataClient.class);

    private final RestClient restClient;
    private final String organizationBaseUrl;
    private final String supplierBaseUrl;
    private final String productBaseUrl;

    public ReferenceDataClient(
            RestClient restClient,
            @Value("${services.organization.base-url}") String organizationBaseUrl,
            @Value("${services.supplier.base-url}") String supplierBaseUrl,
            @Value("${services.product.base-url}") String productBaseUrl
    ) {
        this.restClient = restClient;
        this.organizationBaseUrl = organizationBaseUrl;
        this.supplierBaseUrl = supplierBaseUrl;
        this.productBaseUrl = productBaseUrl;
    }

    public void validateOrganization(Long organizationId) {
        validateExists(
                organizationBaseUrl,
                "/api/organizations/{id}",
                organizationId,
                "Organization",
                "organization-service"
        );
    }

    public void validateSupplier(Long supplierId, Long organizationId) {
        URI uri = UriComponentsBuilder.fromUriString(supplierBaseUrl)
                .path("/api/suppliers/{id}")
                .buildAndExpand(supplierId)
                .toUri();

        try {
            SupplierReference supplier = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(SupplierReference.class);

            if (supplier == null || supplier.id() == null || supplier.organizationId() == null) {
                throw new ReferenceServiceResponseException(
                        "supplier-service returned an incomplete supplier response for supplier " + supplierId);
            }
            if (!organizationId.equals(supplier.organizationId())) {
                throw new SupplierOrganizationMismatchException(supplierId, organizationId);
            }
        } catch (RestClientResponseException ex) {
            throw translate(ex, "Supplier", supplierId, "supplier-service");
        } catch (ResourceAccessException ex) {
            log.warn("supplier-service is unreachable while validating supplier {}", supplierId, ex);
            throw new ReferenceServiceUnavailableException(
                    "supplier-service is unavailable while validating supplier " + supplierId, ex);
        }
    }

    public void validateProduct(Long productId) {
        validateExists(
                productBaseUrl,
                "/api/products/{id}",
                productId,
                "Product",
                "product-service"
        );
    }

    private void validateExists(
            String baseUrl,
            String path,
            Long id,
            String resource,
            String serviceName
    ) {
        URI uri = UriComponentsBuilder.fromUriString(baseUrl)
                .path(path)
                .buildAndExpand(id)
                .toUri();

        try {
            ResponseEntity<Void> response = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .toBodilessEntity();

            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new ReferenceServiceResponseException(
                        serviceName + " returned " + response.getStatusCode().value()
                                + " while validating " + resource.toLowerCase() + " " + id);
            }
        } catch (RestClientResponseException ex) {
            throw translate(ex, resource, id, serviceName);
        } catch (ResourceAccessException ex) {
            log.warn("{} is unreachable while validating {} {}", serviceName, resource, id, ex);
            throw new ReferenceServiceUnavailableException(
                    serviceName + " is unavailable while validating " + resource.toLowerCase() + " " + id, ex);
        }
    }

    private RuntimeException translate(
            RestClientResponseException ex,
            String resource,
            Long id,
            String serviceName
    ) {
        HttpStatusCode status = ex.getStatusCode();
        if (status.isSameCodeAs(HttpStatus.NOT_FOUND)) {
            return new ReferenceNotFoundException(resource, id);
        }
        if (status.is5xxServerError()) {
            log.warn("{} responded with {} while validating {} {}", serviceName, status.value(), resource, id);
            return new ReferenceServiceUnavailableException(
                    serviceName + " is unavailable while validating " + resource.toLowerCase() + " " + id);
        }
        return new ReferenceServiceResponseException(
                serviceName + " returned " + status.value()
                        + " while validating " + resource.toLowerCase() + " " + id);
    }

    private record SupplierReference(Long id, Long organizationId) {
    }
}
