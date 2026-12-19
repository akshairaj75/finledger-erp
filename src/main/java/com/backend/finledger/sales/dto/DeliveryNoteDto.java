package com.backend.finledger.sales.dto;

import com.backend.finledger.sales.entity.DeliveryNoteStatus;

import java.time.LocalDate;
import java.util.List;

public record DeliveryNoteDto(
        Long id,
        Long companyId,
        String deliveryNo,
        Long quotationId,
        String quotationNo,
        Long customerId,
        String customerName,
        String customerCode,
        Long warehouseId,
        String warehouseName,
        LocalDate deliveryDate,
        DeliveryNoteStatus status,
        String driverName,
        String vehicleNo,
        String shippingAddress,
        String notes,
        Long journalEntryId,
        Long invoiceId,
        String invoiceNo,
        List<DeliveryNoteLineDto> lines,
        Long parentDeliveryNoteId,
        String stockStatus
) {
    public DeliveryNoteDto(
            Long id,
            Long companyId,
            String deliveryNo,
            Long quotationId,
            String quotationNo,
            Long customerId,
            String customerName,
            String customerCode,
            Long warehouseId,
            String warehouseName,
            LocalDate deliveryDate,
            DeliveryNoteStatus status,
            String driverName,
            String vehicleNo,
            String shippingAddress,
            String notes,
            Long journalEntryId,
            Long invoiceId,
            String invoiceNo,
            List<DeliveryNoteLineDto> lines) {
        this(id, companyId, deliveryNo, quotationId, quotationNo, customerId, customerName, customerCode,
                warehouseId, warehouseName, deliveryDate, status, driverName, vehicleNo, shippingAddress,
                notes, journalEntryId, invoiceId, invoiceNo, lines, null, null);
    }
}

