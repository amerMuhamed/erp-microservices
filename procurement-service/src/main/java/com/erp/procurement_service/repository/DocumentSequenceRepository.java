package com.erp.procurement_service.repository;

import com.erp.procurement_service.entity.DocumentSequence;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface DocumentSequenceRepository extends JpaRepository<DocumentSequence, Long> {

    @Modifying
    @Query(value = """
            INSERT INTO document_sequences (organization_id, document_type, fiscal_year, last_number)
            VALUES (:organizationId, :documentType, :fiscalYear, 1)
            ON DUPLICATE KEY UPDATE last_number = last_number + 1
            """, nativeQuery = true)
    int increment(
            @Param("organizationId") Long organizationId,
            @Param("documentType") String documentType,
            @Param("fiscalYear") Integer fiscalYear
    );

    @Query(value = """
            SELECT last_number
            FROM document_sequences
            WHERE organization_id = :organizationId
              AND document_type = :documentType
              AND fiscal_year = :fiscalYear
            FOR UPDATE
            """, nativeQuery = true)
    long findLastNumberForUpdate(
            @Param("organizationId") Long organizationId,
            @Param("documentType") String documentType,
            @Param("fiscalYear") Integer fiscalYear
    );
}
