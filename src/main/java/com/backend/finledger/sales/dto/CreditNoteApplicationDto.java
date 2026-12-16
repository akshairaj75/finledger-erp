package com.backend.finledger.sales.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record CreditNoteApplicationDto(
        Long id,
        Long creditNoteId,
        String creditNoteNo,
        Long invoiceId,
        String invoiceNo,
        LocalDate appliedDate,
        BigDecimal amount,
        String notes
) {}
