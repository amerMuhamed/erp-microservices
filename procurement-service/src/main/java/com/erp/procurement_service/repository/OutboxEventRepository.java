package com.erp.procurement_service.repository;

import com.erp.procurement_service.entity.OutboxEvent;
import com.erp.procurement_service.entity.OutboxStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    @Query("""
            select e from OutboxEvent e
            where e.status = :status
              and (e.lockedUntil is null or e.lockedUntil < :now)
            order by e.id asc
            """)
    List<OutboxEvent> findPending(
            @Param("status") OutboxStatus status,
            @Param("now") LocalDateTime now,
            Pageable pageable
    );

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update OutboxEvent e
               set e.lockedUntil = :lockedUntil,
                   e.attempts = e.attempts + 1
             where e.id = :id
               and e.status = :status
               and (e.lockedUntil is null or e.lockedUntil < :now)
            """)
    int claim(
            @Param("id") Long id,
            @Param("status") OutboxStatus status,
            @Param("now") LocalDateTime now,
            @Param("lockedUntil") LocalDateTime lockedUntil
    );

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update OutboxEvent e
               set e.status = :publishedStatus,
                   e.publishedAt = :publishedAt,
                   e.lockedUntil = null,
                   e.lastError = null
             where e.id = :id
               and e.status = :pendingStatus
            """)
    int markPublished(
            @Param("id") Long id,
            @Param("publishedStatus") OutboxStatus publishedStatus,
            @Param("pendingStatus") OutboxStatus pendingStatus,
            @Param("publishedAt") LocalDateTime publishedAt
    );

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update OutboxEvent e
               set e.lastError = :lastError,
                   e.lockedUntil = null
             where e.id = :id
               and e.status = :pendingStatus
            """)
    int markFailed(
            @Param("id") Long id,
            @Param("pendingStatus") OutboxStatus pendingStatus,
            @Param("lastError") String lastError
    );
}
