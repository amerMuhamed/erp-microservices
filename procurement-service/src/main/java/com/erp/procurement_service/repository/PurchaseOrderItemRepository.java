package com.erp.procurement_service.repository;

import com.erp.procurement_service.entity.PurchaseOrderItem;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PurchaseOrderItemRepository extends JpaRepository<PurchaseOrderItem, Long> {

    Optional<PurchaseOrderItem> findByIdAndPurchaseOrderId(Long id, Long purchaseOrderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select item
            from PurchaseOrderItem item
            where item.purchaseOrder.id = :purchaseOrderId
            order by item.id asc
            """)
    List<PurchaseOrderItem> findAllByPurchaseOrderIdForUpdate(@Param("purchaseOrderId") Long purchaseOrderId);
}
