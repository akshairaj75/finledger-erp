package com.backend.finledger.sales.dto;

import com.backend.finledger.sales.entity.InvoiceDocType;
import com.backend.finledger.sales.entity.ZatcaInvoiceType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record InvoiceRequest(
        InvoiceDocType docType,

        @NotNull(message = "Customer ID is required")
        Long customerId,

        @NotNull(message = "Invoice date is required")
        LocalDate invoiceDate,

        LocalDate dueDate,

        String currencyCode,
        BigDecimal exchangeRate,
        String notes,
        Long quotationId,
        Long salespersonUserId,

        @NotEmpty(message = "Invoice must contain at least one line")
        @Valid
        List<InvoiceLineRequest> lines,

        Boolean send,
        ZatcaInvoiceType zatcaInvoiceType,
        Long originalInvoiceId,
        String returnReason,
        Boolean restockInventory,
        Long deliveryNoteId
) {
    public InvoiceRequest(
            InvoiceDocType docType,
            Long customerId,
            LocalDate invoiceDate,
            LocalDate dueDate,
            String currencyCode,
            BigDecimal exchangeRate,
            String notes,
            Long quotationId,
            Long salespersonUserId,
            List<InvoiceLineRequest> lines,
            Boolean send,
            ZatcaInvoiceType zatcaInvoiceType,
            Long originalInvoiceId,
            String returnReason,
            Boolean restockInventory) {
        this(docType, customerId, invoiceDate, dueDate, currencyCode, exchangeRate, notes, quotationId,
                salespersonUserId, lines, send, zatcaInvoiceType, originalInvoiceId, returnReason, restockInventory, null);
    }
    public InvoiceRequest(
            InvoiceDocType docType,
            Long customerId,
            LocalDate invoiceDate,
            LocalDate dueDate,
            String currencyCode,
            BigDecimal exchangeRate,
            String notes,
            Long quotationId,
            Long salespersonUserId,
            List<InvoiceLineRequest> lines) {
        this(docType, customerId, invoiceDate, dueDate, currencyCode, exchangeRate, notes, quotationId, salespersonUserId, lines, null, null, null, null, null);
    }

    public InvoiceRequest(
            InvoiceDocType docType,
            Long customerId,
            LocalDate invoiceDate,
            LocalDate dueDate,
            String currencyCode,
            BigDecimal exchangeRate,
            String notes,
            Long quotationId,
            Long salespersonUserId,
            List<InvoiceLineRequest> lines,
            Boolean send) {
        this(docType, customerId, invoiceDate, dueDate, currencyCode, exchangeRate, notes, quotationId, salespersonUserId, lines, send, null, null, null, null);
    }

    public InvoiceRequest(
            InvoiceDocType docType,
            Long customerId,
            LocalDate invoiceDate,
            LocalDate dueDate,
            String currencyCode,
            BigDecimal exchangeRate,
            String notes,
            Long quotationId,
            Long salespersonUserId,
            List<InvoiceLineRequest> lines,
            Boolean send,
            ZatcaInvoiceType zatcaInvoiceType) {
        this(docType, customerId, invoiceDate, dueDate, currencyCode, exchangeRate, notes, quotationId, salespersonUserId, lines, send, zatcaInvoiceType, null, null, null);
    }
}

