package com.backend.finledger.purchases.dto;

import com.backend.finledger.sales.entity.PaymentMethod;

import java.math.BigDecimal;
import java.time.LocalDate;

public record DebitNoteRefundDto(
        Long id,
        Long debitNoteId,
        Long bankAccountId,
        String bankAccountName,
        Long journalEntryId,
        LocalDate refundDate,
        BigDecimal amount,
        PaymentMethod paymentMethod,
        String reference,
        String notes
) {}
