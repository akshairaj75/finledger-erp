package com.backend.finledger.sales.controller;

import com.backend.finledger.common.PageResponse;
import com.backend.finledger.common.VoidRequest;
import com.backend.finledger.sales.dto.ApplyCreditNoteRequest;
import com.backend.finledger.sales.dto.CreditNoteApplicationDto;
import com.backend.finledger.sales.dto.CreditNoteRefundDto;
import com.backend.finledger.sales.dto.InvoiceDto;
import com.backend.finledger.sales.dto.InvoiceRequest;
import com.backend.finledger.sales.dto.RefundCreditNoteRequest;
import com.backend.finledger.sales.dto.ReturnableInvoiceLineDto;
import com.backend.finledger.sales.entity.InvoiceDocType;
import com.backend.finledger.sales.entity.InvoiceStatus;
import com.backend.finledger.sales.service.InvoiceService;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.zatca.service.ZatcaInvoiceSubmissionService;

import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/invoices")
public class InvoiceController {

    private final InvoiceService invoiceService;
    private final ZatcaInvoiceSubmissionService zatcaSubmissionService;

    @Autowired
    public InvoiceController(InvoiceService invoiceService,
                             ZatcaInvoiceSubmissionService zatcaSubmissionService) {
        this.invoiceService = invoiceService;
        this.zatcaSubmissionService = zatcaSubmissionService;
    }

    public InvoiceController(InvoiceService invoiceService) {
        this(invoiceService, null);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('INVOICE_CREATE')")
    public ResponseEntity<InvoiceDto> createInvoice(@Valid @RequestBody InvoiceRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(invoiceService.createInvoice(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('INVOICE_CREATE')")
    public ResponseEntity<InvoiceDto> updateInvoice(@PathVariable Long id, @Valid @RequestBody InvoiceRequest request) {
        return ResponseEntity.ok(invoiceService.updateInvoice(id, request));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('INVOICE_VIEW')")
    public ResponseEntity<InvoiceDto> getInvoice(@PathVariable Long id) {
        return ResponseEntity.ok(invoiceService.getInvoiceById(id));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('INVOICE_VIEW')")
    public ResponseEntity<PageResponse<InvoiceDto>> getInvoices(
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) InvoiceStatus status,
            @RequestParam(required = false) InvoiceDocType docType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String search,
            @PageableDefault(size = 20, sort = {"invoiceDate", "id"}, direction = Sort.Direction.DESC) Pageable pageable) {
        String effectiveQuery = (q != null && !q.isBlank()) ? q : search;
        return ResponseEntity.ok(invoiceService.getInvoices(customerId, status, docType, from, to, effectiveQuery, pageable));
    }

    @PostMapping("/{id}/send")
    @PreAuthorize("hasAuthority('INVOICE_SEND')")
    public ResponseEntity<InvoiceDto> sendInvoice(@PathVariable Long id) {
        return ResponseEntity.ok(invoiceService.sendInvoice(id));
    }

    @PostMapping("/{id}/void")
    @PreAuthorize("hasAuthority('INVOICE_VOID')")
    public ResponseEntity<InvoiceDto> voidInvoice(
            @PathVariable Long id,
            @RequestParam(required = false) String reason,
            @RequestBody(required = false) VoidRequest body) {
        return ResponseEntity.ok(invoiceService.voidInvoice(id, VoidRequest.resolveReason(body, reason)));
    }

    @GetMapping("/{id}/returnable-lines")
    @PreAuthorize("hasAuthority('INVOICE_VIEW')")
    public ResponseEntity<java.util.List<ReturnableInvoiceLineDto>> getReturnableLines(@PathVariable Long id) {
        return ResponseEntity.ok(invoiceService.getReturnableLines(id));
    }

    @PostMapping("/{id}/refund")
    @PreAuthorize("hasAuthority('INVOICE_SEND')")
    public ResponseEntity<InvoiceDto> refundCreditNote(
            @PathVariable Long id,
            @Valid @RequestBody RefundCreditNoteRequest request) {
        return ResponseEntity.ok(invoiceService.refundCreditNote(id, request));
    }

    @GetMapping("/{id}/refunds")
    @PreAuthorize("hasAuthority('INVOICE_VIEW')")
    public ResponseEntity<java.util.List<CreditNoteRefundDto>> getCreditNoteRefunds(@PathVariable Long id) {
        return ResponseEntity.ok(invoiceService.getCreditNoteRefunds(id));
    }

    @PostMapping("/{id}/apply")
    @PreAuthorize("hasAuthority('INVOICE_SEND')")
    public ResponseEntity<InvoiceDto> applyCreditNote(
            @PathVariable Long id,
            @Valid @RequestBody ApplyCreditNoteRequest request) {
        return ResponseEntity.ok(invoiceService.applyCreditNote(id, request));
    }

    @GetMapping("/{id}/applications")
    @PreAuthorize("hasAuthority('INVOICE_VIEW')")
    public ResponseEntity<java.util.List<CreditNoteApplicationDto>> getCreditNoteApplications(@PathVariable Long id) {
        return ResponseEntity.ok(invoiceService.getCreditNoteApplications(id));
    }

    @DeleteMapping("/{id}/applications/{applicationId}")
    @PreAuthorize("hasAuthority('INVOICE_SEND')")
    public ResponseEntity<InvoiceDto> unapplyCreditNote(
            @PathVariable Long id,
            @PathVariable Long applicationId) {
        return ResponseEntity.ok(invoiceService.unapplyCreditNote(id, applicationId));
    }

    @GetMapping("/{id}/pdf")
    @PreAuthorize("hasAuthority('INVOICE_VIEW')")
    public ResponseEntity<byte[]> getInvoicePdf(@PathVariable Long id) {
        byte[] pdfBytes = invoiceService.generateInvoicePdf(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDispositionFormData("inline", "invoice-" + id + ".pdf");
        return new ResponseEntity<>(pdfBytes, headers, HttpStatus.OK);
    }

    @PostMapping("/{id}/zatca-submit")
    @PreAuthorize("hasAuthority('INVOICE_SEND')")
    public ResponseEntity<InvoiceDto> submitToZatca(@PathVariable Long id) {
        zatcaSubmissionService.submitInvoice(CurrentUser.getCompanyId(), id);
        return ResponseEntity.ok(invoiceService.getInvoiceById(id));
    }

    @GetMapping("/{id}/zatca-xml")
    @PreAuthorize("hasAuthority('INVOICE_VIEW')")
    public ResponseEntity<byte[]> downloadZatcaXml(@PathVariable Long id) {
        String xml = zatcaSubmissionService.getInvoiceXml(CurrentUser.getCompanyId(), id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_XML);
        headers.setContentDispositionFormData("attachment", "invoice-" + id + "-zatca.xml");
        return new ResponseEntity<>(xml.getBytes(StandardCharsets.UTF_8), headers, HttpStatus.OK);
    }
}

