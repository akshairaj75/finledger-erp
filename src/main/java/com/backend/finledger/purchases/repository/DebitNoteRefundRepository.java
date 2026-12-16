package com.backend.finledger.purchases.repository;

import com.backend.finledger.purchases.entity.DebitNoteRefund;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DebitNoteRefundRepository extends JpaRepository<DebitNoteRefund, Long> {

    List<DebitNoteRefund> findByCompanyIdAndDebitNoteIdOrderByRefundDateDescIdDesc(Long companyId, Long debitNoteId);
}
