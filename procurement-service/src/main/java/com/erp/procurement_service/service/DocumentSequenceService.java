package com.erp.procurement_service.service;

import com.erp.procurement_service.repository.DocumentSequenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DocumentSequenceService {

    private final DocumentSequenceRepository documentSequenceRepository;

    /**
     * Increments and reads the sequence inside the caller's transaction. The row lock acquired by
     * the upsert and the following locking read is held until that transaction commits or rolls back.
     * READ_COMMITTED avoids MySQL REPEATABLE_READ gap locks that would otherwise make different
     * organization/year rows block each other.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long nextNumber(Long organizationId, String documentType, int fiscalYear) {
        documentSequenceRepository.increment(organizationId, documentType, fiscalYear);
        return documentSequenceRepository.findLastNumberForUpdate(
                organizationId, documentType, fiscalYear);
    }
}
