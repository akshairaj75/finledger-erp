package com.backend.finledger.sales.repository;

import com.backend.finledger.sales.entity.CreditNoteApplication;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CreditNoteApplicationRepository extends JpaRepository<CreditNoteApplication, Long> {

    @Query("SELECT a FROM CreditNoteApplication a WHERE a.companyId = :companyId " +
           "AND (a.creditNoteId = :docId OR a.invoiceId = :docId) " +
           "ORDER BY a.appliedDate DESC, a.id DESC")
    List<CreditNoteApplication> findByCompanyIdAndDocumentId(
            @Param("companyId") Long companyId,
            @Param("docId") Long docId);

    Optional<CreditNoteApplication> findByCompanyIdAndId(Long companyId, Long id);
}
