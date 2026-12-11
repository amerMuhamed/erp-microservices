package com.erp.procurement_service.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
@Table(
        name = "document_sequences",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_document_sequences_scope",
                columnNames = {"organization_id", "document_type", "fiscal_year"}
        )
)
public class DocumentSequence {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull(message = "Organization id is required")
    @Positive(message = "Organization id must be positive")
    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @NotBlank(message = "Document type is required")
    @Size(max = 50, message = "Document type must not exceed 50 characters")
    @Column(name = "document_type", nullable = false, length = 50)
    private String documentType;

    @NotNull(message = "Fiscal year is required")
    @Positive(message = "Fiscal year must be positive")
    @Column(name = "fiscal_year", nullable = false)
    private Integer fiscalYear;

    @NotNull(message = "Last number is required")
    @PositiveOrZero(message = "Last number must not be negative")
    @Column(name = "last_number", nullable = false)
    private Long lastNumber;

    protected DocumentSequence() {
    }

    public DocumentSequence(Long organizationId, String documentType, Integer fiscalYear, Long lastNumber) {
        this.organizationId = organizationId;
        this.documentType = documentType;
        this.fiscalYear = fiscalYear;
        this.lastNumber = lastNumber;
    }
}
