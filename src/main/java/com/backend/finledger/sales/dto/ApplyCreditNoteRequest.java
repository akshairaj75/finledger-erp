package com.backend.finledger.sales.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ApplyCreditNoteRequest(
        @NotNull(message = "Target invoice ID is required")
        Long invoiceId,

        @NotNull(message = "Applied date is required")
        LocalDate appliedDate,

        @NotNull(message = "Amount is required")
        @DecimalMin(value = "0.01", message = "Amount must be greater than zero")
        BigDecimal amount,

        String notes
) {}
