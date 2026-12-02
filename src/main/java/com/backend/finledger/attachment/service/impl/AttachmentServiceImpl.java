package com.backend.finledger.attachment.service.impl;

import com.backend.finledger.attachment.dto.AttachmentDto;
import com.backend.finledger.attachment.entity.Attachment;
import com.backend.finledger.attachment.repository.AttachmentRepository;
import com.backend.finledger.attachment.service.AttachmentService;
import com.backend.finledger.attachment.service.FileStorageService;
import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.ForbiddenException;
import com.backend.finledger.crm.entity.Quotation;
import com.backend.finledger.crm.entity.QuotationStatus;
import com.backend.finledger.crm.repository.QuotationRepository;
import com.backend.finledger.expense.entity.Expense;
import com.backend.finledger.expense.entity.ExpenseStatus;
import com.backend.finledger.expense.repository.ExpenseRepository;
import com.backend.finledger.inventory.entity.AdjustmentStatus;
import com.backend.finledger.inventory.entity.StockAdjustment;
import com.backend.finledger.inventory.repository.StockAdjustmentRepository;
import com.backend.finledger.ledger.entity.JournalEntry;
import com.backend.finledger.ledger.entity.JournalStatus;
import com.backend.finledger.ledger.repository.JournalEntryRepository;
import com.backend.finledger.purchases.entity.Bill;
import com.backend.finledger.purchases.entity.BillStatus;
import com.backend.finledger.purchases.repository.BillRepository;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceStatus;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.security.CurrentUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Objects;

@Service
public class AttachmentServiceImpl implements AttachmentService {

    private final AttachmentRepository attachmentRepository;
    private final FileStorageService fileStorageService;
    private final ExpenseRepository expenseRepository;
    private final InvoiceRepository invoiceRepository;
    private final BillRepository billRepository;
    private final QuotationRepository quotationRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final StockAdjustmentRepository stockAdjustmentRepository;

    public AttachmentServiceImpl(AttachmentRepository attachmentRepository,
                                 FileStorageService fileStorageService,
                                 ExpenseRepository expenseRepository) {
        this(attachmentRepository, fileStorageService, expenseRepository, null, null, null, null, null);
    }

    @Autowired
    public AttachmentServiceImpl(AttachmentRepository attachmentRepository,
                                 FileStorageService fileStorageService,
                                 ExpenseRepository expenseRepository,
                                 @Autowired(required = false) InvoiceRepository invoiceRepository,
                                 @Autowired(required = false) BillRepository billRepository,
                                 @Autowired(required = false) QuotationRepository quotationRepository,
                                 @Autowired(required = false) JournalEntryRepository journalEntryRepository,
                                 @Autowired(required = false) StockAdjustmentRepository stockAdjustmentRepository) {
        this.attachmentRepository = attachmentRepository;
        this.fileStorageService = fileStorageService;
        this.expenseRepository = expenseRepository;
        this.invoiceRepository = invoiceRepository;
        this.billRepository = billRepository;
        this.quotationRepository = quotationRepository;
        this.journalEntryRepository = journalEntryRepository;
        this.stockAdjustmentRepository = stockAdjustmentRepository;
    }

    @Override
    @Transactional
    @PreAuthorize("hasAnyAuthority('EXPENSE_CREATE','EXPENSE_APPROVE','INVOICE_CREATE','BILL_CREATE','JOURNAL_CREATE','CUSTOMER_EDIT','VENDOR_EDIT','LEAD_EDIT','OPPORTUNITY_EDIT','SETTINGS_EDIT')")
    public AttachmentDto uploadAttachment(String entityType, Long entityId, MultipartFile file) {
        Long companyId = CurrentUser.getCompanyId();
        Long userId = CurrentUser.getUserId();

        if (entityType == null || entityType.isBlank()) {
            throw new BusinessException("INVALID_ENTITY_TYPE", "Entity type must be provided.");
        }
        if (entityId == null) {
            throw new BusinessException("INVALID_ENTITY_ID", "Entity ID must be provided.");
        }
        if (file == null || file.isEmpty()) {
            throw new BusinessException("EMPTY_FILE", "Upload file cannot be empty.");
        }

        String normalizedType = entityType.trim().toUpperCase();
        validateParentForUpload(companyId, normalizedType, entityId);

        String storageKey = fileStorageService.store(companyId, normalizedType, entityId, file);

        Attachment attachment = new Attachment(
                companyId,
                normalizedType,
                entityId,
                file.getOriginalFilename() != null ? file.getOriginalFilename() : "attachment",
                file.getContentType() != null ? file.getContentType() : "application/octet-stream",
                file.getSize(),
                storageKey,
                userId
        );

        Attachment saved = attachmentRepository.save(attachment);
        return toDto(saved);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAnyAuthority('EXPENSE_VIEW','EXPENSE_CREATE','EXPENSE_APPROVE','EXPENSE_REIMBURSE','INVOICE_VIEW','INVOICE_CREATE','BILL_VIEW','BILL_CREATE','JOURNAL_VIEW','CUSTOMER_VIEW','VENDOR_VIEW','LEAD_VIEW','OPPORTUNITY_VIEW','SETTINGS_EDIT')")
    public AttachmentDto getAttachmentById(Long id) {
        Long companyId = CurrentUser.getCompanyId();
        Attachment attachment = attachmentRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("ATTACHMENT_NOT_FOUND", "Attachment not found with id: " + id));
        assertExpenseAttachmentAccessIfApplicable(companyId, attachment.getEntityType(), attachment.getEntityId());
        return toDto(attachment);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAnyAuthority('EXPENSE_VIEW','EXPENSE_CREATE','EXPENSE_APPROVE','EXPENSE_REIMBURSE','INVOICE_VIEW','INVOICE_CREATE','BILL_VIEW','BILL_CREATE','JOURNAL_VIEW','CUSTOMER_VIEW','VENDOR_VIEW','LEAD_VIEW','OPPORTUNITY_VIEW','SETTINGS_EDIT')")
    public Resource downloadAttachment(Long id) {
        Long companyId = CurrentUser.getCompanyId();
        Attachment attachment = attachmentRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("ATTACHMENT_NOT_FOUND", "Attachment not found with id: " + id));
        assertExpenseAttachmentAccessIfApplicable(companyId, attachment.getEntityType(), attachment.getEntityId());
        return fileStorageService.loadAsResource(attachment.getStorageKey());
    }

    @Override
    @Transactional
    @PreAuthorize("hasAnyAuthority('EXPENSE_CREATE','EXPENSE_APPROVE','INVOICE_CREATE','BILL_CREATE','JOURNAL_CREATE','CUSTOMER_EDIT','VENDOR_EDIT','LEAD_EDIT','OPPORTUNITY_EDIT','SETTINGS_EDIT')")
    public void deleteAttachment(Long id) {
        Long companyId = CurrentUser.getCompanyId();
        Attachment attachment = attachmentRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("ATTACHMENT_NOT_FOUND", "Attachment not found with id: " + id));

        String entityType = attachment.getEntityType() != null ? attachment.getEntityType().trim().toUpperCase() : "";
        Long entityId = attachment.getEntityId();

        // Enforce: "Remove (draft documents only)" strictly across all stateful/immutable entity types
        switch (entityType) {
            case "EXPENSE" -> {
                Expense expense = expenseRepository.findByCompanyIdAndId(companyId, entityId)
                        .orElseThrow(() -> new BusinessException("ATTACHMENT_LOCKED", "Parent expense not found; attachment cannot be deleted."));
                assertExpenseAttachmentAccess(expense);
                if (expense.getStatus() != ExpenseStatus.DRAFT) {
                    throw new BusinessException("ATTACHMENT_LOCKED", "Attachments can only be deleted for draft documents.");
                }
            }
            case "INVOICE" -> {
                if (invoiceRepository != null) {
                    Invoice invoice = invoiceRepository.findByCompanyIdAndId(companyId, entityId)
                            .orElseThrow(() -> new BusinessException("ATTACHMENT_LOCKED", "Parent invoice not found; attachment cannot be deleted."));
                    if (invoice.getStatus() != InvoiceStatus.DRAFT) {
                        throw new BusinessException("ATTACHMENT_LOCKED", "Attachments can only be deleted for draft documents.");
                    }
                }
            }
            case "BILL" -> {
                if (billRepository != null) {
                    Bill bill = billRepository.findByCompanyIdAndId(companyId, entityId)
                            .orElseThrow(() -> new BusinessException("ATTACHMENT_LOCKED", "Parent bill not found; attachment cannot be deleted."));
                    if (bill.getStatus() != BillStatus.DRAFT) {
                        throw new BusinessException("ATTACHMENT_LOCKED", "Attachments can only be deleted for draft documents.");
                    }
                }
            }
            case "QUOTATION" -> {
                if (quotationRepository != null) {
                    Quotation quotation = quotationRepository.findByCompanyIdAndId(companyId, entityId)
                            .orElseThrow(() -> new BusinessException("ATTACHMENT_LOCKED", "Parent quotation not found; attachment cannot be deleted."));
                    if (quotation.getStatus() != QuotationStatus.DRAFT) {
                        throw new BusinessException("ATTACHMENT_LOCKED", "Attachments can only be deleted for draft documents.");
                    }
                }
            }
            case "JOURNAL", "JOURNAL_ENTRY" -> {
                if (journalEntryRepository != null) {
                    JournalEntry journalEntry = journalEntryRepository.findByCompanyIdAndId(companyId, entityId)
                            .orElseThrow(() -> new BusinessException("ATTACHMENT_LOCKED", "Parent journal entry not found; attachment cannot be deleted."));
                    if (journalEntry.getStatus() != JournalStatus.DRAFT) {
                        throw new BusinessException("ATTACHMENT_LOCKED", "Attachments can only be deleted for draft documents.");
                    }
                }
            }
            case "STOCK_ADJUSTMENT", "ADJUSTMENT" -> {
                if (stockAdjustmentRepository != null) {
                    StockAdjustment adjustment = stockAdjustmentRepository.findByCompanyIdAndId(companyId, entityId)
                            .orElseThrow(() -> new BusinessException("ATTACHMENT_LOCKED", "Parent stock adjustment not found; attachment cannot be deleted."));
                    if (adjustment.getStatus() != AdjustmentStatus.DRAFT) {
                        throw new BusinessException("ATTACHMENT_LOCKED", "Attachments can only be deleted for draft documents.");
                    }
                }
            }
            case "RECEIPT", "PAYMENT", "STOCK_TRANSFER", "TRANSFER" ->
                    throw new BusinessException("ATTACHMENT_LOCKED", "Attachments cannot be deleted for posted or immutable document types: " + entityType);
            case "LEAD", "OPPORTUNITY", "CUSTOMER", "VENDOR", "ITEM", "COMPANY" -> {
                // Non-stateful master/CRM records allow attachment removal by authorized users
            }
            default -> throw new BusinessException("ATTACHMENT_LOCKED", "Attachments cannot be deleted for unknown entity type: " + entityType);
        }

        fileStorageService.delete(attachment.getStorageKey());
        attachmentRepository.delete(attachment);
    }

    private void validateParentForUpload(Long companyId, String normalizedType, Long entityId) {
        switch (normalizedType) {
            case "EXPENSE" -> {
                Expense expense = expenseRepository.findByCompanyIdAndId(companyId, entityId)
                        .orElseThrow(() -> new BusinessException("EXPENSE_NOT_FOUND", "Expense not found with id: " + entityId));
                assertExpenseAttachmentAccess(expense);
                if (expense.getStatus() == ExpenseStatus.VOID) {
                    throw new BusinessException("INVALID_STATUS", "Cannot attach files to a voided expense.");
                }
            }
            case "INVOICE" -> {
                if (invoiceRepository != null) {
                    Invoice invoice = invoiceRepository.findByCompanyIdAndId(companyId, entityId)
                            .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Invoice not found with id: " + entityId));
                    if (invoice.getStatus() == InvoiceStatus.VOID) {
                        throw new BusinessException("INVALID_STATUS", "Cannot attach files to a voided invoice.");
                    }
                }
            }
            case "BILL" -> {
                if (billRepository != null) {
                    Bill bill = billRepository.findByCompanyIdAndId(companyId, entityId)
                            .orElseThrow(() -> new BusinessException("BILL_NOT_FOUND", "Bill not found with id: " + entityId));
                    if (bill.getStatus() == BillStatus.VOID) {
                        throw new BusinessException("INVALID_STATUS", "Cannot attach files to a voided bill.");
                    }
                }
            }
            case "QUOTATION" -> {
                if (quotationRepository != null) {
                    Quotation quotation = quotationRepository.findByCompanyIdAndId(companyId, entityId)
                            .orElseThrow(() -> new BusinessException("QUOTATION_NOT_FOUND", "Quotation not found with id: " + entityId));
                    if (quotation.getStatus() == QuotationStatus.REJECTED || quotation.getStatus() == QuotationStatus.EXPIRED) {
                        throw new BusinessException("INVALID_STATUS", "Cannot attach files to a " + quotation.getStatus() + " quotation.");
                    }
                }
            }
            case "JOURNAL", "JOURNAL_ENTRY" -> {
                if (journalEntryRepository != null) {
                    JournalEntry je = journalEntryRepository.findByCompanyIdAndId(companyId, entityId)
                            .orElseThrow(() -> new BusinessException("JOURNAL_NOT_FOUND", "Journal entry not found with id: " + entityId));
                    if (je.getStatus() == JournalStatus.VOID) {
                        throw new BusinessException("INVALID_STATUS", "Cannot attach files to a voided journal entry.");
                    }
                }
            }
            case "STOCK_ADJUSTMENT", "ADJUSTMENT" -> {
                if (stockAdjustmentRepository != null) {
                    StockAdjustment adj = stockAdjustmentRepository.findByCompanyIdAndId(companyId, entityId)
                            .orElseThrow(() -> new BusinessException("ADJUSTMENT_NOT_FOUND", "Stock adjustment not found with id: " + entityId));
                    if (adj.getStatus() == AdjustmentStatus.VOID) {
                        throw new BusinessException("INVALID_STATUS", "Cannot attach files to a voided stock adjustment.");
                    }
                }
            }
            case "LEAD", "OPPORTUNITY", "CUSTOMER", "VENDOR", "ITEM", "COMPANY", "RECEIPT", "PAYMENT", "STOCK_TRANSFER", "TRANSFER" -> {
                // Valid entity types
            }
            default -> throw new BusinessException("INVALID_ENTITY_TYPE", "Unsupported attachment entity type: " + normalizedType);
        }
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAnyAuthority('EXPENSE_VIEW','EXPENSE_CREATE','EXPENSE_APPROVE','EXPENSE_REIMBURSE','INVOICE_VIEW','INVOICE_CREATE','BILL_VIEW','BILL_CREATE','JOURNAL_VIEW','CUSTOMER_VIEW','VENDOR_VIEW','LEAD_VIEW','OPPORTUNITY_VIEW','SETTINGS_EDIT')")
    public List<AttachmentDto> getAttachmentsByEntity(String entityType, Long entityId) {
        Long companyId = CurrentUser.getCompanyId();
        String normalizedType = entityType.toUpperCase();
        assertExpenseAttachmentAccessIfApplicable(companyId, normalizedType, entityId);
        return attachmentRepository.findByCompanyIdAndEntityTypeAndEntityId(companyId, normalizedType, entityId)
                .stream()
                .map(this::toDto)
                .toList();
    }

    private void assertExpenseAttachmentAccessIfApplicable(Long companyId, String entityType, Long entityId) {
        if ("EXPENSE".equalsIgnoreCase(entityType)) {
            expenseRepository.findByCompanyIdAndId(companyId, entityId)
                    .ifPresent(this::assertExpenseAttachmentAccess);
        }
    }

    private void assertExpenseAttachmentAccess(Expense expense) {
        if (CurrentUser.hasAnyAuthority("EXPENSE_APPROVE", "EXPENSE_REIMBURSE", "REPORT_VIEW", "SETTINGS_EDIT")) {
            return;
        }
        Long currentUserId = CurrentUser.getUserId();
        if (!Objects.equals(expense.getEmployeeUserId(), currentUserId)
                && !Objects.equals(expense.getCreatedBy(), currentUserId)) {
            throw new ForbiddenException("ACCESS_DENIED", "You do not have permission to access attachments for this expense.");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public long countAttachments(String entityType, Long entityId) {
        Long companyId = CurrentUser.getCompanyId();
        return attachmentRepository.countByCompanyIdAndEntityTypeAndEntityId(companyId, entityType.toUpperCase(), entityId);
    }

    private AttachmentDto toDto(Attachment a) {
        return new AttachmentDto(
                a.getId(),
                a.getCompanyId(),
                a.getEntityType(),
                a.getEntityId(),
                a.getFileName(),
                a.getContentType(),
                a.getSizeBytes(),
                a.getStorageKey(),
                a.getUploadedBy(),
                a.getUploadedAt()
        );
    }
}

