package com.backend.finledger.sales.repository;

import com.backend.finledger.sales.entity.CreditNoteRefund;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface CreditNoteRefundRepository extends JpaRepository<CreditNoteRefund, Long> {

    List<CreditNoteRefund> findByCompanyIdAndCreditNoteIdOrderByRefundDateDescIdDesc(Long companyId, Long creditNoteId);

    @Query("SELECT r FROM CreditNoteRefund r, Invoice i " +
           "WHERE r.creditNoteId = i.id AND r.companyId = :companyId " +
           "AND i.customerId = :customerId AND r.refundDate < :beforeDate")
    List<CreditNoteRefund> findRefundsBeforeDate(
            @Param("companyId") Long companyId,
            @Param("customerId") Long customerId,
            @Param("beforeDate") LocalDate beforeDate);

    @Query("SELECT r FROM CreditNoteRefund r, Invoice i " +
           "WHERE r.creditNoteId = i.id AND r.companyId = :companyId " +
           "AND i.customerId = :customerId AND r.refundDate BETWEEN :fromDate AND :toDate " +
           "ORDER BY r.refundDate ASC, r.id ASC")
    List<CreditNoteRefund> findRefundsForStatement(
            @Param("companyId") Long companyId,
            @Param("customerId") Long customerId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate);
}
