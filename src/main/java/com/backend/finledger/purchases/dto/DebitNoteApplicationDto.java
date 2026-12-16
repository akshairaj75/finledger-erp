package com.backend.finledger.purchases.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record DebitNoteApplicationDto(
        Long id,
        Long debitNoteId,
        String debitNoteNo,
        Long billId,
        String billNo,
        LocalDate appliedDate,
        BigDecimal amount,
        String notes
) {}
