package com.backend.finledger.ledger.controller;

import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.PageResponse;
import com.backend.finledger.ledger.dto.CreateJournalEntryRequest;
import com.backend.finledger.ledger.dto.JournalEntryDto;
import com.backend.finledger.ledger.entity.JournalSourceType;
import com.backend.finledger.ledger.entity.JournalStatus;
import com.backend.finledger.ledger.service.PostingService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/journal-entries")
public class JournalEntryController {

    private final PostingService postingService;

    public JournalEntryController(PostingService postingService) {
        this.postingService = postingService;
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('JOURNAL_VIEW','LEDGER_VIEW','REPORT_VIEW','ACCOUNT_VIEW')")
    public ResponseEntity<PageResponse<JournalEntryDto>> getJournalEntries(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) JournalStatus status,
            @RequestParam(required = false) JournalSourceType sourceType,
            @PageableDefault(sort = "entryDate", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(postingService.getJournalEntries(from, to, status, sourceType, pageable));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('JOURNAL_VIEW','LEDGER_VIEW','REPORT_VIEW','ACCOUNT_VIEW')")
    public ResponseEntity<JournalEntryDto> getJournalEntryById(@PathVariable Long id) {
        return ResponseEntity.ok(postingService.getJournalEntryById(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('JOURNAL_CREATE') or hasAuthority('JOURNAL_POST')")
    public ResponseEntity<JournalEntryDto> createJournalEntry(@Valid @RequestBody CreateJournalEntryRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(postingService.createJournalEntry(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('JOURNAL_CREATE') or hasAuthority('JOURNAL_POST')")
    public ResponseEntity<JournalEntryDto> updateJournalEntry(
            @PathVariable Long id,
            @Valid @RequestBody CreateJournalEntryRequest request) {
        return ResponseEntity.ok(postingService.updateDraftJournalEntry(id, request));
    }

    @PostMapping("/{id}/post")
    @PreAuthorize("hasAuthority('JOURNAL_POST')")
    public ResponseEntity<JournalEntryDto> postJournalEntry(@PathVariable Long id) {
        return ResponseEntity.ok(postingService.postJournalEntry(id));
    }

    @PostMapping("/{id}/reverse")
    @PreAuthorize("hasAuthority('JOURNAL_VOID')")
    public ResponseEntity<JournalEntryDto> reverseJournalEntry(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body) {
        JournalEntryDto entry = postingService.getJournalEntryById(id);
        if (entry.sourceType() != null
                && entry.sourceType() != JournalSourceType.MANUAL
                && entry.sourceType() != JournalSourceType.OPENING
                && entry.sourceType() != JournalSourceType.CLOSING) {
            throw new BusinessException("SUBLEDGER_REVERSAL_BLOCKED",
                    "Cannot reverse a " + entry.sourceType() + " journal entry directly. Please void the source document instead.");
        }
        String reason = (body != null) ? body.get("reason") : null;
        return ResponseEntity.ok(postingService.reverseJournalEntry(id, reason));
    }
}

