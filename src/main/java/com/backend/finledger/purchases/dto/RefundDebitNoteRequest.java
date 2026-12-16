package com.backend.finledger.purchases.dto;

import com.backend.finledger.sales.entity.PaymentMethod;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

public record RefundDebitNoteRequest(
        @NotNull(message = "Bank / cash account is required")
        Long bankAccountId,

        @NotNull(message = "Refund date is required")
        LocalDate refundDate,

        @NotNull(message = "Refund amount is required")
        @DecimalMin(value = "0.01", message = "Refund amount must be greater than zero")
        BigDecimal amount,

        @NotNull(message = "Payment method is required")
        PaymentMethod paymentMethod,

        String reference,
        String notes
) {}
