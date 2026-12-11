package com.erp.procurement_service.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
@Table(
        name = "purchase_orders",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_purchase_orders_organization_order_number",
                columnNames = {"organization_id", "order_number"}
        ),
        indexes = {
                @Index(name = "idx_purchase_orders_organization_id", columnList = "organization_id"),
                @Index(name = "idx_purchase_orders_supplier_id", columnList = "supplier_id"),
                @Index(name = "idx_purchase_orders_status", columnList = "status")
        }
)
public class PurchaseOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull(message = "Organization id is required")
    @Positive(message = "Organization id must be positive")
    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @NotNull(message = "Supplier id is required")
    @Positive(message = "Supplier id must be positive")
    @Column(name = "supplier_id", nullable = false)
    private Long supplierId;

    @Size(max = 50, message = "Order number must not exceed 50 characters")
    @Column(name = "order_number", length = 50)
    private String orderNumber;

    @NotNull(message = "Purchase order status is required")
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private PurchaseOrderStatus status = PurchaseOrderStatus.DRAFT;

    @NotNull(message = "Total amount is required")
    @Column(name = "total_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO.setScale(2);

    @OneToMany(mappedBy = "purchaseOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<PurchaseOrderItem> items = new ArrayList<>();

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected PurchaseOrder() {
    }

    public PurchaseOrder(Long organizationId, Long supplierId) {
        this.organizationId = organizationId;
        this.supplierId = supplierId;
    }

    public PurchaseOrder(Long organizationId, Long supplierId, String orderNumber) {
        this.organizationId = organizationId;
        this.supplierId = supplierId;
        this.orderNumber = orderNumber;
    }

    public void addItem(PurchaseOrderItem item) {
        items.add(item);
        item.setPurchaseOrder(this);
    }

    public void removeItem(PurchaseOrderItem item) {
        items.remove(item);
        item.setPurchaseOrder(null);
    }
}
