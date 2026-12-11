package com.erp.inventory_service.repository;

import com.erp.inventory_service.entity.ProcessedGoodsReceiptEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

@Repository
public interface ProcessedGoodsReceiptEventRepository
        extends JpaRepository<ProcessedGoodsReceiptEvent, Long> {

    boolean existsByEventId(String eventId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            INSERT IGNORE INTO processed_goods_receipt_events (event_id, processed_at)
            VALUES (:eventId, :processedAt)
            """, nativeQuery = true)
    int insertIfAbsent(
            @Param("eventId") String eventId,
            @Param("processedAt") LocalDateTime processedAt
    );
}
