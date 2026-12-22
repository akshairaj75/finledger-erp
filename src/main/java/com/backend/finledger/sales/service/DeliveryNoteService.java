package com.backend.finledger.sales.service;

import com.backend.finledger.common.PageResponse;
import com.backend.finledger.crm.dto.ConvertToInvoiceResponse;
import com.backend.finledger.sales.dto.DeliveryNoteDto;
import com.backend.finledger.sales.dto.DeliveryNoteRequest;
import com.backend.finledger.sales.entity.DeliveryNoteStatus;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;

public interface DeliveryNoteService {
    PageResponse<DeliveryNoteDto> listDeliveryNotes(DeliveryNoteStatus status, String search, Pageable pageable);
    DeliveryNoteDto getDeliveryNoteById(Long id);
    DeliveryNoteDto createFromQuotation(Long quotationId);
    DeliveryNoteDto updateDeliveryNote(Long id, DeliveryNoteRequest request);
    DeliveryNoteDto dispatchDeliveryNote(Long id);
    DeliveryNoteDto dispatchDeliveryNote(Long id, boolean createBackorder);
    ConvertToInvoiceResponse convertToInvoice(Long id);
    ConvertToInvoiceResponse convertToInvoice(Long id, LocalDate invoiceDate);
    ConvertToInvoiceResponse convertToInvoice(Long id, LocalDate invoiceDate, LocalDate dueDate, String notes);
    DeliveryNoteDto voidDeliveryNote(Long id, String reason);
    byte[] generateDeliveryNotePdf(Long id);
}

