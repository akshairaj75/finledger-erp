package com.backend.finledger.sales.dto;

import com.backend.finledger.sales.entity.InvoiceDocType;
import com.backend.finledger.sales.entity.InvoiceStatus;
import com.backend.finledger.sales.entity.ZatcaInvoiceType;
import com.backend.finledger.zatca.entity.ZatcaStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record InvoiceDto(
        Long id,
        Long companyId,
        String invoiceNo,
        InvoiceDocType docType,
        Long customerId,
        String customerName,
        String customerCode,
        LocalDate invoiceDate,
        LocalDate dueDate,
        String currencyCode,
        BigDecimal exchangeRate,
        BigDecimal subtotal,
        BigDecimal discountTotal,
        BigDecimal taxTotal,
        BigDecimal total,
        BigDecimal amountPaid,
        BigDecimal balanceDue,
        InvoiceStatus status,
        String notes,
        Long quotationId,
        Long salespersonUserId,
        Long journalEntryId,
        List<InvoiceLineDto> lines,
        String zatcaUuid,
        ZatcaStatus zatcaStatus,
        String zatcaError,
        String zatcaQrCode,
        ZatcaInvoiceType zatcaInvoiceType,
        Long originalInvoiceId,
        String originalInvoiceNo,
        String returnReason,
        Boolean restockInventory
) {
    public InvoiceDto(
            Long id,
            Long companyId,
            String invoiceNo,
            InvoiceDocType docType,
            Long customerId,
            String customerName,
            String customerCode,
            LocalDate invoiceDate,
            LocalDate dueDate,
            String currencyCode,
            BigDecimal exchangeRate,
            BigDecimal subtotal,
            BigDecimal discountTotal,
            BigDecimal taxTotal,
            BigDecimal total,
            BigDecimal amountPaid,
            BigDecimal balanceDue,
            InvoiceStatus status,
            String notes,
            Long quotationId,
            Long salespersonUserId,
            Long journalEntryId,
            List<InvoiceLineDto> lines,
            String zatcaUuid,
            ZatcaStatus zatcaStatus,
            String zatcaError,
            String zatcaQrCode) {
        this(id, companyId, invoiceNo, docType, customerId, customerName, customerCode,
                invoiceDate, dueDate, currencyCode, exchangeRate, subtotal, discountTotal,
                taxTotal, total, amountPaid, balanceDue, status, notes, quotationId,
                salespersonUserId, journalEntryId, lines, zatcaUuid, zatcaStatus,
                zatcaError, zatcaQrCode, null, null, null, null, Boolean.TRUE);
    }

    public InvoiceDto(
            Long id,
            Long companyId,
            String invoiceNo,
            InvoiceDocType docType,
            Long customerId,
            String customerName,
            String customerCode,
            LocalDate invoiceDate,
            LocalDate dueDate,
            String currencyCode,
            BigDecimal exchangeRate,
            BigDecimal subtotal,
            BigDecimal discountTotal,
            BigDecimal taxTotal,
            BigDecimal total,
            BigDecimal amountPaid,
            BigDecimal balanceDue,
            InvoiceStatus status,
            String notes,
            Long quotationId,
            Long salespersonUserId,
            Long journalEntryId,
            List<InvoiceLineDto> lines,
            String zatcaUuid,
            ZatcaStatus zatcaStatus,
            String zatcaError,
            String zatcaQrCode,
            ZatcaInvoiceType zatcaInvoiceType) {
        this(id, companyId, invoiceNo, docType, customerId, customerName, customerCode,
                invoiceDate, dueDate, currencyCode, exchangeRate, subtotal, discountTotal,
                taxTotal, total, amountPaid, balanceDue, status, notes, quotationId,
                salespersonUserId, journalEntryId, lines, zatcaUuid, zatcaStatus,
                zatcaError, zatcaQrCode, zatcaInvoiceType, null, null, null, Boolean.TRUE);
    }
}

