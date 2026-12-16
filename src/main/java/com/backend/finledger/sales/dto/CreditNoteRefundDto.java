package com.backend.finledger.sales.dto;

import com.backend.finledger.sales.entity.PaymentMethod;

import java.math.BigDecimal;
import java.time.LocalDate;

public record CreditNoteRefundDto(
        Long id,
        Long creditNoteId,
        Long bankAccountId,
        String bankAccountName,
        Long journalEntryId,
        LocalDate refundDate,
        BigDecimal amount,
        PaymentMethod paymentMethod,
        String reference,
        String notes
) {}
