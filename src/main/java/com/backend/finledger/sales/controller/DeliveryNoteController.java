package com.backend.finledger.sales.controller;

import com.backend.finledger.common.PageResponse;
import com.backend.finledger.crm.dto.ConvertToInvoiceResponse;
import com.backend.finledger.sales.dto.DeliveryNoteDto;
import com.backend.finledger.sales.dto.DeliveryNoteRequest;
import com.backend.finledger.sales.entity.DeliveryNoteStatus;
import com.backend.finledger.sales.service.DeliveryNoteService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/delivery-notes")
public class DeliveryNoteController {

    private final DeliveryNoteService deliveryNoteService;

    public DeliveryNoteController(DeliveryNoteService deliveryNoteService) {
        this.deliveryNoteService = deliveryNoteService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('INVOICE_VIEW') or hasAuthority('QUOTATION_VIEW')")
    public ResponseEntity<PageResponse<DeliveryNoteDto>> list(
            @RequestParam(required = false) DeliveryNoteStatus status,
            @RequestParam(required = false) String search,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(deliveryNoteService.listDeliveryNotes(status, search, pageable));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('INVOICE_VIEW') or hasAuthority('QUOTATION_VIEW')")
    public ResponseEntity<DeliveryNoteDto> getById(@PathVariable Long id) {
        return ResponseEntity.ok(deliveryNoteService.getDeliveryNoteById(id));
    }

    @PostMapping("/from-quotation/{quotationId}")
    @PreAuthorize("hasAuthority('QUOTATION_CONVERT') or hasAuthority('INVOICE_CREATE')")
    public ResponseEntity<DeliveryNoteDto> createFromQuotation(@PathVariable Long quotationId) {
        return ResponseEntity.status(HttpStatus.CREATED).body(deliveryNoteService.createFromQuotation(quotationId));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('QUOTATION_CONVERT') or hasAuthority('INVOICE_CREATE')")
    public ResponseEntity<DeliveryNoteDto> update(
            @PathVariable Long id,
            @Valid @RequestBody DeliveryNoteRequest request) {
        return ResponseEntity.ok(deliveryNoteService.updateDeliveryNote(id, request));
    }

    @PostMapping("/{id}/dispatch")
    @PreAuthorize("hasAuthority('INVOICE_SEND') or hasAuthority('INVOICE_CREATE') or hasAuthority('STOCK_ADJUST')")
    public ResponseEntity<DeliveryNoteDto> dispatch(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean createBackorder) {
        return ResponseEntity.ok(deliveryNoteService.dispatchDeliveryNote(id, createBackorder));
    }

    @PostMapping("/{id}/convert-to-invoice")
    @PreAuthorize("hasAuthority('QUOTATION_CONVERT') or hasAuthority('INVOICE_CREATE')")
    public ResponseEntity<ConvertToInvoiceResponse> convertToInvoice(
            @PathVariable Long id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) java.time.LocalDate invoiceDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) java.time.LocalDate dueDate,
            @RequestParam(required = false) String notes) {
        return ResponseEntity.ok(deliveryNoteService.convertToInvoice(id, invoiceDate, dueDate, notes));
    }

    @PostMapping("/{id}/void")
    @PreAuthorize("hasAuthority('INVOICE_VOID') or hasAuthority('QUOTATION_CONVERT')")
    public ResponseEntity<DeliveryNoteDto> voidDeliveryNote(
            @PathVariable Long id,
            @RequestParam(required = false) String reason) {
        return ResponseEntity.ok(deliveryNoteService.voidDeliveryNote(id, reason));
    }

    @GetMapping("/{id}/pdf")
    @PreAuthorize("hasAuthority('INVOICE_VIEW') or hasAuthority('QUOTATION_VIEW')")
    public ResponseEntity<byte[]> getPdf(@PathVariable Long id) {
        byte[] pdf = deliveryNoteService.generateDeliveryNotePdf(id);
        DeliveryNoteDto dn = deliveryNoteService.getDeliveryNoteById(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDispositionFormData("inline", "delivery-note-" + dn.deliveryNo() + ".pdf");
        return new ResponseEntity<>(pdf, headers, HttpStatus.OK);
    }
}

