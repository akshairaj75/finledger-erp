package com.backend.finledger.sales.repository;

import com.backend.finledger.sales.entity.DeliveryNote;
import com.backend.finledger.sales.entity.DeliveryNoteStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DeliveryNoteRepository extends JpaRepository<DeliveryNote, Long> {

    Optional<DeliveryNote> findByCompanyIdAndId(Long companyId, Long id);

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

