package com.backend.finledger.purchases.service;

import com.backend.finledger.common.PageResponse;
import com.backend.finledger.purchases.dto.ApplyDebitNoteRequest;
import com.backend.finledger.purchases.dto.BillDto;
import com.backend.finledger.purchases.dto.BillRequest;
import com.backend.finledger.purchases.dto.DebitNoteApplicationDto;
import com.backend.finledger.purchases.dto.DebitNoteRefundDto;
import com.backend.finledger.purchases.dto.RefundDebitNoteRequest;
import com.backend.finledger.purchases.dto.ReturnableBillLineDto;
import com.backend.finledger.purchases.entity.BillDocType;
import com.backend.finledger.purchases.entity.BillStatus;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;

public interface BillService {

    BillDto createBill(BillRequest request);

    BillDto updateBill(Long id, BillRequest request);

    BillDto getBillById(Long id);

    PageResponse<BillDto> getBills(Long vendorId, Pageable pageable);

    PageResponse<BillDto> getBills(
            Long vendorId,
            BillStatus status,
            LocalDate from,
            LocalDate to,
            String q,
            Pageable pageable);

    PageResponse<BillDto> getBills(
            Long vendorId,
            BillStatus status,
            BillDocType docType,
            LocalDate from,
            LocalDate to,
            String q,
            Pageable pageable);

    BillDto approveBill(Long id);

    BillDto voidBill(Long id, String reason);

    java.util.List<ReturnableBillLineDto> getReturnableLines(Long originalBillId);

    BillDto refundDebitNote(Long debitNoteId, RefundDebitNoteRequest request);

    java.util.List<DebitNoteRefundDto> getDebitNoteRefunds(Long debitNoteId);

    BillDto applyDebitNote(Long debitNoteId, ApplyDebitNoteRequest request);

    java.util.List<DebitNoteApplicationDto> getDebitNoteApplications(Long documentId);

    BillDto unapplyDebitNote(Long debitNoteId, Long applicationId);
}

