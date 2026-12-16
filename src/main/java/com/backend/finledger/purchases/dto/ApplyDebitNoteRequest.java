package com.backend.finledger.purchases.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ApplyDebitNoteRequest(
        @NotNull(message = "Target bill ID is required")
        Long billId,

        @NotNull(message = "Applied date is required")
        LocalDate appliedDate,

        @NotNull(message = "Amount is required")
        @DecimalMin(value = "0.01", message = "Amount must be greater than zero")
        BigDecimal amount,

        String notes
) {}
