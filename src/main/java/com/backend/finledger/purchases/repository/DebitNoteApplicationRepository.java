package com.backend.finledger.purchases.repository;

import com.backend.finledger.purchases.entity.DebitNoteApplication;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DebitNoteApplicationRepository extends JpaRepository<DebitNoteApplication, Long> {

    @Query("SELECT a FROM DebitNoteApplication a WHERE a.companyId = :companyId " +
           "AND (a.debitNoteId = :docId OR a.billId = :docId) " +
           "ORDER BY a.appliedDate DESC, a.id DESC")
    List<DebitNoteApplication> findByCompanyIdAndDocumentId(
            @Param("companyId") Long companyId,
            @Param("docId") Long docId);

    Optional<DebitNoteApplication> findByCompanyIdAndId(Long companyId, Long id);
}
