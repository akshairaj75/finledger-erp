package com.backend.finledger.sales.repository;

import com.backend.finledger.sales.entity.DeliveryNote;
import com.backend.finledger.sales.entity.DeliveryNoteStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DeliveryNoteRepository extends JpaRepository<DeliveryNote, Long> {

    Optional<DeliveryNote> findByCompanyIdAndId(Long companyId, Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM DeliveryNote d WHERE d.companyId = :companyId AND d.id = :id")
    Optional<DeliveryNote> findByCompanyIdAndIdForUpdate(@Param("companyId") Long companyId, @Param("id") Long id);

    @Modifying
    @Query("""
            UPDATE DeliveryNote d
            SET d.status = :invoicedStatus, d.invoiceId = :invoiceId
            WHERE d.companyId = :companyId
              AND d.id = :id
              AND d.status = :dispatchedStatus
              AND d.invoiceId IS NULL
            """)
    int claimForInvoice(
            @Param("companyId") Long companyId,
            @Param("id") Long id,
            @Param("invoiceId") Long invoiceId,
            @Param("dispatchedStatus") DeliveryNoteStatus dispatchedStatus,
            @Param("invoicedStatus") DeliveryNoteStatus invoicedStatus);

    List<DeliveryNote> findByCompanyIdAndQuotationId(Long companyId, Long quotationId);

    @Query("""
            SELECT d FROM DeliveryNote d
            WHERE d.companyId = :companyId
              AND (:status IS NULL OR d.status = :status)
              AND (:search IS NULL OR LOWER(d.deliveryNo) LIKE LOWER(CONCAT('%', :search, '%')))
            ORDER BY d.deliveryDate DESC, d.id DESC
            """)
    Page<DeliveryNote> search(
            @Param("companyId") Long companyId,
            @Param("status") DeliveryNoteStatus status,
            @Param("search") String search,
            Pageable pageable);
}

