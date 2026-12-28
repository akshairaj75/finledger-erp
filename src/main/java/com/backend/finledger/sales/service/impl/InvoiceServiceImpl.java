package com.backend.finledger.sales.service.impl;

import com.backend.finledger.attachment.service.FileStorageService;
import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.DocType;
import com.backend.finledger.common.ForbiddenException;
import com.backend.finledger.common.NumberSeriesService;
import com.backend.finledger.common.PageResponse;
import com.backend.finledger.common.pdf.FinLedgerPdfTheme;
import com.backend.finledger.common.pdf.PdfBillingHelper;
import com.backend.finledger.common.pdf.PdfBrandingHeaderBuilder;
import com.backend.finledger.common.pdf.PdfCellRenderers;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.currency.entity.ExchangeRate;
import com.backend.finledger.currency.repository.ExchangeRateRepository;
import com.backend.finledger.ledger.entity.*;
import com.backend.finledger.ledger.repository.*;
import com.backend.finledger.ledger.service.PostingService;
import com.backend.finledger.inventory.entity.Item;
import com.backend.finledger.inventory.entity.ItemType;
import com.backend.finledger.inventory.entity.MovementType;
import com.backend.finledger.inventory.entity.StockBalance;
import com.backend.finledger.inventory.entity.StockMovement;
import com.backend.finledger.inventory.entity.StockSourceType;
import com.backend.finledger.inventory.entity.Warehouse;
import com.backend.finledger.inventory.repository.ItemRepository;
import com.backend.finledger.inventory.repository.StockBalanceRepository;
import com.backend.finledger.inventory.repository.WarehouseRepository;
import com.backend.finledger.crm.entity.QuotationStatus;
import com.backend.finledger.crm.repository.QuotationRepository;
import com.backend.finledger.inventory.service.StockService;
import com.backend.finledger.ledger.dto.JournalEntryDto;
import com.backend.finledger.ledger.dto.JournalLineRequest;
import com.backend.finledger.ledger.dto.SourceDocumentPostingRequest;
import com.backend.finledger.banking.entity.BankAccount;
import com.backend.finledger.banking.repository.BankAccountRepository;
import com.backend.finledger.sales.dto.*;
import com.backend.finledger.sales.entity.CreditNoteApplication;
import com.backend.finledger.sales.entity.DeliveryNote;
import com.backend.finledger.sales.entity.DeliveryNoteLine;
import com.backend.finledger.sales.entity.DeliveryNoteStatus;
import com.backend.finledger.sales.repository.DeliveryNoteRepository;
import com.backend.finledger.sales.entity.CreditNoteRefund;
import com.backend.finledger.sales.entity.Customer;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceDocType;
import com.backend.finledger.sales.entity.InvoiceLine;
import com.backend.finledger.sales.entity.InvoiceStatus;
import com.backend.finledger.sales.entity.ZatcaInvoiceType;
import com.backend.finledger.sales.mapper.SalesMapper;
import com.backend.finledger.sales.repository.CreditNoteApplicationRepository;
import com.backend.finledger.sales.repository.CreditNoteRefundRepository;
import com.backend.finledger.sales.repository.CustomerRepository;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.sales.service.InvoiceService;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.tax.entity.TaxRate;
import com.backend.finledger.tax.repository.TaxRateRepository;
import com.backend.finledger.tax.service.TaxCalculator;
import com.backend.finledger.zatca.entity.ZatcaStatus;
import com.backend.finledger.zatca.repository.ZatcaConfigRepository;
import com.backend.finledger.zatca.validation.ZatcaValidator;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

import com.backend.finledger.common.mail.MailService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class InvoiceServiceImpl implements InvoiceService {

    private static final Logger log = LoggerFactory.getLogger(InvoiceServiceImpl.class);

    private final InvoiceRepository invoiceRepository;
    private final CustomerRepository customerRepository;
    private final TaxRateRepository taxRateRepository;
    private final AccountRepository accountRepository;
    private final CompanyRepository companyRepository;
    private final PostingService postingService;
    private final NumberSeriesService numberSeriesService;
    private final TaxCalculator taxCalculator;
    private final SalesMapper salesMapper;
    private final ItemRepository itemRepository;
    private final WarehouseRepository warehouseRepository;
    private final StockService stockService;
    private final MailService mailService;
    private final FileStorageService fileStorageService;

    @Autowired(required = false)
    private ExchangeRateRepository exchangeRateRepository;

    @Autowired(required = false)
    private BankAccountRepository bankAccountRepository;

    @Autowired(required = false)
    private CreditNoteRefundRepository creditNoteRefundRepository;

    @Autowired(required = false)
    private CreditNoteApplicationRepository creditNoteApplicationRepository;

    @Autowired(required = false)
    private QuotationRepository quotationRepository;

    @Autowired(required = false)
    private StockBalanceRepository stockBalanceRepository;

    @Autowired(required = false)
    private DeliveryNoteRepository deliveryNoteRepository;

    @Autowired(required = false)
    private ZatcaConfigRepository zatcaConfigRepository;

    public void setZatcaConfigRepository(ZatcaConfigRepository zatcaConfigRepository) {
        this.zatcaConfigRepository = zatcaConfigRepository;
    }

    public void setDeliveryNoteRepository(DeliveryNoteRepository deliveryNoteRepository) {
        this.deliveryNoteRepository = deliveryNoteRepository;
    }

    public void setBankAccountRepository(BankAccountRepository bankAccountRepository) {
        this.bankAccountRepository = bankAccountRepository;
    }

    public void setCreditNoteRefundRepository(CreditNoteRefundRepository creditNoteRefundRepository) {
        this.creditNoteRefundRepository = creditNoteRefundRepository;
    }

    public void setCreditNoteApplicationRepository(CreditNoteApplicationRepository creditNoteApplicationRepository) {
        this.creditNoteApplicationRepository = creditNoteApplicationRepository;
    }

    public InvoiceServiceImpl(InvoiceRepository invoiceRepository,
                              CustomerRepository customerRepository,
                              TaxRateRepository taxRateRepository,
                              AccountRepository accountRepository,
                              CompanyRepository companyRepository,
                              PostingService postingService,
                              NumberSeriesService numberSeriesService,
                              TaxCalculator taxCalculator,
                              SalesMapper salesMapper,
                              ItemRepository itemRepository,
                              WarehouseRepository warehouseRepository,
                              StockService stockService,
                              MailService mailService) {
        this(invoiceRepository, customerRepository, taxRateRepository, accountRepository,
                companyRepository, postingService, numberSeriesService, taxCalculator,
                salesMapper, itemRepository, warehouseRepository, stockService, mailService, null);
    }

    @Autowired
    public InvoiceServiceImpl(InvoiceRepository invoiceRepository,
                              CustomerRepository customerRepository,
                              TaxRateRepository taxRateRepository,
                              AccountRepository accountRepository,
                              CompanyRepository companyRepository,
                              PostingService postingService,
                              NumberSeriesService numberSeriesService,
                              TaxCalculator taxCalculator,
                              SalesMapper salesMapper,
                              ItemRepository itemRepository,
                              WarehouseRepository warehouseRepository,
                              StockService stockService,
                              MailService mailService,
                              FileStorageService fileStorageService) {
        this.invoiceRepository = invoiceRepository;
        this.customerRepository = customerRepository;
        this.taxRateRepository = taxRateRepository;
        this.accountRepository = accountRepository;
        this.companyRepository = companyRepository;
        this.postingService = postingService;
        this.numberSeriesService = numberSeriesService;
        this.taxCalculator = taxCalculator;
        this.salesMapper = salesMapper;
        this.itemRepository = itemRepository;
        this.warehouseRepository = warehouseRepository;
        this.stockService = stockService;
        this.mailService = mailService;
        this.fileStorageService = fileStorageService;
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('INVOICE_CREATE')")
    public InvoiceDto createInvoice(InvoiceRequest request) {
        Long companyId = CurrentUser.getCompanyId();

        Customer customer = customerRepository.findByCompanyIdAndId(companyId, request.customerId())
                .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND", "Customer not found with id: " + request.customerId()));

        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new BusinessException("COMPANY_NOT_FOUND", "Company not found"));

        Invoice invoice = new Invoice();
        invoice.setCompanyId(companyId);
        invoice.setInvoiceNo("DRAFT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        invoice.setDocType(request.docType() != null ? request.docType() : InvoiceDocType.INVOICE);
        invoice.setZatcaInvoiceType(resolveZatcaInvoiceType(request.zatcaInvoiceType(), customer));
        invoice.setCustomerId(customer.getId());
        invoice.setInvoiceDate(request.invoiceDate());
        invoice.setReturnReason(request.returnReason());
        invoice.setRestockInventory(request.restockInventory() != null ? request.restockInventory() : Boolean.TRUE);

        LocalDate dueDate = request.dueDate();
        if (dueDate == null) {
            short terms = customer.getPaymentTermsDays() != null ? customer.getPaymentTermsDays() : 30;
            dueDate = request.invoiceDate().plusDays(terms);
        }
        invoice.setDueDate(dueDate);

        String currency = request.currencyCode() != null ? request.currencyCode() : customer.getCurrencyCode();
        if (currency == null) {
            currency = company.getBaseCurrency();
        }
        currency = currency.toUpperCase(Locale.ROOT);
        invoice.setCurrencyCode(currency);
        invoice.setExchangeRate(resolveExchangeRate(
                companyId, currency, company.getBaseCurrency(), request.invoiceDate(), request.exchangeRate()));

        invoice.setStatus(InvoiceStatus.DRAFT);
        invoice.setNotes(request.notes());
        invoice.setQuotationId(request.quotationId());
        invoice.setDeliveryNoteId(request.deliveryNoteId());
        invoice.setSalespersonUserId(request.salespersonUserId());

        DeliveryNote claimedDeliveryNote = null;
        if (request.deliveryNoteId() != null) {
            claimedDeliveryNote = validateDeliveryNoteForInvoice(companyId, invoice, request, customer.getId());
        }

        Map<Long, BigDecimal> originalUnitCosts = Map.of();
        if (invoice.getDocType() == InvoiceDocType.CREDIT_NOTE && request.originalInvoiceId() != null) {
            originalUnitCosts = validateAndBindOriginalInvoice(companyId, invoice, request, null);
            customer = customerRepository.findByCompanyIdAndId(companyId, invoice.getCustomerId()).orElse(customer);
        }

        populateAndCalculateLines(invoice, request.lines(), companyId, originalUnitCosts);

        Invoice saved = invoiceRepository.save(invoice);
        if (claimedDeliveryNote != null) {
            claimDeliveryNoteForInvoice(companyId, claimedDeliveryNote, saved.getId());
        }
        if (Boolean.TRUE.equals(request.send())) {
            if (!CurrentUser.hasAuthority("INVOICE_SEND")) {
                throw new ForbiddenException("INVOICE_SEND_FORBIDDEN", "You do not have permission to send invoices.");
            }
            return sendInvoice(saved.getId());
        }
        return mapToDtoWithCustomer(saved, customer);
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('INVOICE_CREATE')")
    public InvoiceDto updateInvoice(Long id, InvoiceRequest request) {
        Long companyId = CurrentUser.getCompanyId();

        Invoice invoice = invoiceRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Invoice not found with id: " + id));

        if (invoice.getStatus() != InvoiceStatus.DRAFT) {
            throw new BusinessException("INVOICE_NOT_EDITABLE", "Only draft invoices can be edited. Current status: " + invoice.getStatus());
        }

        if (invoice.getDeliveryNoteId() == null && request.deliveryNoteId() != null) {
            throw new BusinessException("DELIVERY_NOTE_LINK_NOT_ALLOWED",
                    "Cannot link a Delivery Note to an existing invoice. Create the invoice from the Delivery Note instead.");
        }
        if (invoice.getDeliveryNoteId() != null) {
            if (request.deliveryNoteId() != null && !java.util.Objects.equals(invoice.getDeliveryNoteId(), request.deliveryNoteId())) {
                throw new BusinessException("DELIVERY_NOTE_INVOICE_LOCKED",
                        "Cannot change the Delivery Note linked to an invoice.");
            }
            if (!java.util.Objects.equals(invoice.getCustomerId(), request.customerId())) {
                throw new BusinessException("DELIVERY_NOTE_INVOICE_LOCKED",
                        "Cannot change the customer on an invoice linked to a Delivery Note.");
            }
            List<InvoiceLine> existingLines = invoice.getLines();
            if (request.lines() == null || request.lines().size() != existingLines.size()) {
                throw new BusinessException("DELIVERY_NOTE_INVOICE_LOCKED",
                        "Cannot add or remove lines on an invoice linked to a Delivery Note.");
            }
            for (int i = 0; i < existingLines.size(); i++) {
                InvoiceLine existing = existingLines.get(i);
                InvoiceLineRequest incoming = request.lines().get(i);
                if (!java.util.Objects.equals(existing.getItemId(), incoming.itemId())
                        || existing.getQuantity().compareTo(incoming.quantity()) != 0) {
                    throw new BusinessException("DELIVERY_NOTE_INVOICE_LOCKED",
                            "Cannot change items or quantities on an invoice linked to a Delivery Note.");
                }
            }
        }

        Customer customer = customerRepository.findByCompanyIdAndId(companyId, request.customerId())
                .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND", "Customer not found with id: " + request.customerId()));

        invoice.setDocType(request.docType() != null ? request.docType() : invoice.getDocType());
        ZatcaInvoiceType requestedZatcaType = request.zatcaInvoiceType() != null
                ? request.zatcaInvoiceType()
                : invoice.getZatcaInvoiceType();
        invoice.setZatcaInvoiceType(resolveZatcaInvoiceType(requestedZatcaType, customer));
        invoice.setCustomerId(customer.getId());
        invoice.setInvoiceDate(request.invoiceDate());

        LocalDate dueDate = request.dueDate();
        if (dueDate == null) {
            short terms = customer.getPaymentTermsDays() != null ? customer.getPaymentTermsDays() : 30;
            dueDate = request.invoiceDate().plusDays(terms);
        }
        invoice.setDueDate(dueDate);

        if (request.currencyCode() != null) {
            invoice.setCurrencyCode(request.currencyCode());
        }
        if (request.exchangeRate() != null && request.exchangeRate().compareTo(BigDecimal.ZERO) > 0) {
            invoice.setExchangeRate(request.exchangeRate());
        }
        invoice.setNotes(request.notes());
        invoice.setQuotationId(request.quotationId());
        if (invoice.getDeliveryNoteId() == null) {
            invoice.setDeliveryNoteId(null);
        }
        invoice.setSalespersonUserId(request.salespersonUserId());
        if (request.returnReason() != null) {
            invoice.setReturnReason(request.returnReason());
        }
        if (request.restockInventory() != null) {
            invoice.setRestockInventory(request.restockInventory());
        }

        Map<Long, BigDecimal> originalUnitCosts = Map.of();
        if (invoice.getDocType() == InvoiceDocType.CREDIT_NOTE && request.originalInvoiceId() != null) {
            originalUnitCosts = validateAndBindOriginalInvoice(companyId, invoice, request, invoice.getId());
            customer = customerRepository.findByCompanyIdAndId(companyId, invoice.getCustomerId()).orElse(customer);
        }

        invoice.clearLines();
        populateAndCalculateLines(invoice, request.lines(), companyId, originalUnitCosts);

        Invoice saved = invoiceRepository.save(invoice);
        if (Boolean.TRUE.equals(request.send())) {
            if (!CurrentUser.hasAuthority("INVOICE_SEND")) {
                throw new ForbiddenException("INVOICE_SEND_FORBIDDEN", "You do not have permission to send invoices.");
            }
            return sendInvoice(saved.getId());
        }
        return mapToDtoWithCustomer(saved, customer);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('INVOICE_VIEW')")
    public InvoiceDto getInvoiceById(Long id) {
        Long companyId = CurrentUser.getCompanyId();
        Invoice invoice = invoiceRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Invoice not found with id: " + id));

        Customer customer = customerRepository.findByCompanyIdAndId(companyId, invoice.getCustomerId()).orElse(null);
        return mapToDtoWithCustomer(invoice, customer);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('INVOICE_VIEW')")
    public PageResponse<InvoiceDto> getInvoices(Long customerId, Pageable pageable) {
        return getInvoices(customerId, null, null, null, null, null, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('INVOICE_VIEW')")
    public PageResponse<InvoiceDto> getInvoices(
            Long customerId,
            InvoiceStatus status,
            InvoiceDocType docType,
            LocalDate from,
            LocalDate to,
            String q,
            Pageable pageable) {
        Long companyId = CurrentUser.getCompanyId();
        String searchTerm = (q != null && !q.isBlank()) ? q.trim() : null;
        Page<Invoice> page = invoiceRepository.searchInvoices(
                companyId, customerId, status, docType, from, to, searchTerm, pageable);

        return PageResponse.from(page.map(inv -> {
            Customer cust = customerRepository.findByCompanyIdAndId(companyId, inv.getCustomerId()).orElse(null);
            return mapToDtoWithCustomer(inv, cust);
        }));
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('INVOICE_SEND')")
    public InvoiceDto sendInvoice(Long id) {
        Long companyId = CurrentUser.getCompanyId();

        Invoice invoice = invoiceRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Invoice not found with id: " + id));

        if (invoice.getStatus() != InvoiceStatus.DRAFT) {
            throw new BusinessException("INVALID_STATUS", "Only draft invoices can be sent/posted. Current status: " + invoice.getStatus());
        }

        Customer customer = customerRepository.findByCompanyIdAndId(companyId, invoice.getCustomerId())
                .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND", "Customer not found for id: " + invoice.getCustomerId()));

        if (zatcaConfigRepository != null) {
            boolean zatcaOnboarded = zatcaConfigRepository.findByCompanyId(companyId)
                    .map(cfg -> cfg.getProductionCsid() != null && !cfg.getProductionCsid().isBlank())
                    .orElse(false);
            if (zatcaOnboarded) {
                if (invoice.getDocType() == InvoiceDocType.CREDIT_NOTE) {
                    if (invoice.getOriginalInvoiceId() == null) {
                        throw new BusinessException("ORIGINAL_INVOICE_REQUIRED",
                                "Credit Note must reference an original invoice before posting when ZATCA is enabled.");
                    }
                    String reason = invoice.getReturnReason() != null ? invoice.getReturnReason().trim() : "";
                    if (reason.length() < 3) {
                        throw new BusinessException("RETURN_REASON_REQUIRED",
                                "Credit Note requires a return reason (at least 3 characters) for ZATCA KSA-10 before posting.");
                    }
                }
                Company company = companyRepository.findById(companyId)
                        .orElseThrow(() -> new BusinessException("COMPANY_NOT_FOUND", "Company not found: " + companyId));
                ZatcaValidator.validateInvoiceForZatca(invoice, company, customer);
            }
        }

        DocType numberSeriesDocType = (invoice.getDocType() == InvoiceDocType.INVOICE) ? DocType.INVOICE : DocType.CREDIT_NOTE;
        String generatedNo = numberSeriesService.generateNextNumber(companyId, numberSeriesDocType);
        invoice.setInvoiceNo(generatedNo);
        invoice.setStatus(InvoiceStatus.SENT);

        List<JournalLineRequest> journalLines = new ArrayList<>();

        if (invoice.getDocType() == InvoiceDocType.INVOICE) {
            journalLines.add(new JournalLineRequest(
                    customer.getArAccountId(),
                    null,
                    "AR - Invoice #" + invoice.getInvoiceNo(),
                    invoice.getTotal(),
                    BigDecimal.ZERO,
                    PartyType.CUSTOMER,
                    customer.getId()
            ));

            for (InvoiceLine line : invoice.getLines()) {
                BigDecimal netAmount = line.getLineTotal().subtract(line.getTaxAmount());
                if (netAmount.compareTo(BigDecimal.ZERO) > 0) {
                    journalLines.add(new JournalLineRequest(
                            line.getAccountId(),
                            line.getCostCenterId(),
                            line.getDescription(),
                            BigDecimal.ZERO,
                            netAmount,
                            null,
                            null
                    ));
                }

                if (line.getTaxAmount().compareTo(BigDecimal.ZERO) > 0 && line.getTaxRateId() != null) {
                    TaxRate taxRate = taxRateRepository.findByCompanyIdAndId(companyId, line.getTaxRateId())
                            .orElseThrow(() -> new BusinessException("TAX_RATE_NOT_FOUND", "Tax rate not found for id: " + line.getTaxRateId()));

                    Long taxAccountId = taxRate.getSalesAccountId();
                    if (taxAccountId == null) {
                        throw new BusinessException("TAX_ACCOUNT_MISSING", "Tax rate " + taxRate.getCode() + " is missing a sales GL account");
                    }

                    journalLines.add(new JournalLineRequest(
                            taxAccountId,
                            line.getCostCenterId(),
                            "Output VAT (" + taxRate.getCode() + ") - " + invoice.getInvoiceNo(),
                            BigDecimal.ZERO,
                            line.getTaxAmount(),
                            null,
                            null
                    ));
                }

                // Inventory stock issue and COGS posting (skipped when already dispatched via Delivery Note)
                if (line.getItemId() != null && invoice.getDeliveryNoteId() == null) {
                    itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).ifPresent(item -> {
                        if (item.getItemType() == ItemType.INVENTORY) {
                            Long whId = resolveWarehouseId(companyId, line.getWarehouseId());

                            BigDecimal reservedToConsume = invoice.getQuotationId() != null ? line.getQuantity() : BigDecimal.ZERO;

                            StockMovement sm = stockService.issueStock(
                                    companyId,
                                    item.getId(),
                                    whId,
                                    line.getQuantity(),
                                    MovementType.SALE,
                                    StockSourceType.INVOICE,
                                    invoice.getId(),
                                    line.getId(),
                                    null,
                                    reservedToConsume,
                                    invoice.getInvoiceDate()
                            );

                            line.setUnitCost(sm.getUnitCost());
                            BigDecimal cogsBaseVal = line.getQuantity().multiply(sm.getUnitCost()).setScale(2, RoundingMode.HALF_UP);
                            BigDecimal invRate = (invoice.getExchangeRate() != null && invoice.getExchangeRate().compareTo(BigDecimal.ZERO) > 0)
                                    ? invoice.getExchangeRate() : BigDecimal.ONE;
                            BigDecimal cogsTxVal = invRate.compareTo(BigDecimal.ONE) == 0
                                    ? cogsBaseVal
                                    : cogsBaseVal.divide(invRate, 2, RoundingMode.HALF_UP);

                            if (cogsBaseVal.compareTo(BigDecimal.ZERO) > 0) {
                                Long cogsAcc = item.getCogsAccountId();
                                if (cogsAcc == null) {
                                    cogsAcc = accountRepository.findByCompanyIdAndCode(companyId, "5100")
                                            .or(() -> accountRepository.findByCompanyIdAndCode(companyId, "5000"))
                                            .map(Account::getId)
                                            .orElse(line.getAccountId());
                                }

                                Long invAcc = item.getInventoryAccountId();
                                if (invAcc == null) {
                                    invAcc = accountRepository.findByCompanyIdAndCode(companyId, "1300")
                                            .map(Account::getId)
                                            .orElse(line.getAccountId());
                                }

                                journalLines.add(new JournalLineRequest(
                                        cogsAcc,
                                        line.getCostCenterId(),
                                        "COGS (" + item.getSku() + ") - " + invoice.getInvoiceNo(),
                                        cogsTxVal,
                                        BigDecimal.ZERO,
                                        null,
                                        null,
                                        cogsBaseVal,
                                        BigDecimal.ZERO
                                ));

                                journalLines.add(new JournalLineRequest(
                                        invAcc,
                                        line.getCostCenterId(),
                                        "Inventory Relief (" + item.getSku() + ") - " + invoice.getInvoiceNo(),
                                        BigDecimal.ZERO,
                                        cogsTxVal,
                                        null,
                                        null,
                                        BigDecimal.ZERO,
                                        cogsBaseVal
                                ));
                            }
                        }
                    });
                }
            }
        } else {
            // CREDIT NOTE
            if (invoice.getOriginalInvoiceId() != null) {
                validateCreditQuantitiesForPosting(companyId, invoice);
            }

            for (InvoiceLine line : invoice.getLines()) {
                BigDecimal netAmount = line.getLineTotal().subtract(line.getTaxAmount());
                if (netAmount.compareTo(BigDecimal.ZERO) > 0) {
                    journalLines.add(new JournalLineRequest(
                            line.getAccountId(),
                            line.getCostCenterId(),
                            "Credit: " + line.getDescription(),
                            netAmount,
                            BigDecimal.ZERO,
                            null,
                            null
                    ));
                }

                if (line.getTaxAmount().compareTo(BigDecimal.ZERO) > 0 && line.getTaxRateId() != null) {
                    TaxRate taxRate = taxRateRepository.findByCompanyIdAndId(companyId, line.getTaxRateId())
                            .orElseThrow(() -> new BusinessException("TAX_RATE_NOT_FOUND", "Tax rate not found for id: " + line.getTaxRateId()));

                    Long taxAccountId = taxRate.getSalesAccountId();
                    if (taxAccountId == null) {
                        throw new BusinessException("TAX_ACCOUNT_MISSING", "Tax rate " + taxRate.getCode() + " is missing a sales GL account");
                    }

                    journalLines.add(new JournalLineRequest(
                            taxAccountId,
                            line.getCostCenterId(),
                            "Output VAT Reversal (" + taxRate.getCode() + ") - " + invoice.getInvoiceNo(),
                            line.getTaxAmount(),
                            BigDecimal.ZERO,
                            null,
                            null
                    ));
                }

                // Inventory stock return and COGS reversal (if restockInventory is true)
                if (Boolean.TRUE.equals(invoice.getRestockInventory()) && line.getItemId() != null) {
                    itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).ifPresent(item -> {
                        if (item.getItemType() == ItemType.INVENTORY) {
                            Long whId = resolveWarehouseId(companyId, line.getWarehouseId());
                            BigDecimal returnUnitCost = line.getUnitCost() != null
                                    ? line.getUnitCost()
                                    : (item.getPurchasePrice() != null ? item.getPurchasePrice() : BigDecimal.ZERO);

                            stockService.receiveStock(
                                    companyId,
                                    item.getId(),
                                    whId,
                                    line.getQuantity(),
                                    returnUnitCost,
                                    MovementType.SALE_RETURN,
                                    StockSourceType.INVOICE,
                                    invoice.getId(),
                                    line.getId(),
                                    null,
                                    invoice.getInvoiceDate()
                            );

                            line.setUnitCost(returnUnitCost);
                            BigDecimal cogsBaseVal = line.getQuantity().multiply(returnUnitCost).setScale(2, RoundingMode.HALF_UP);
                            BigDecimal invRate = (invoice.getExchangeRate() != null && invoice.getExchangeRate().compareTo(BigDecimal.ZERO) > 0)
                                    ? invoice.getExchangeRate() : BigDecimal.ONE;
                            BigDecimal cogsTxVal = invRate.compareTo(BigDecimal.ONE) == 0
                                    ? cogsBaseVal
                                    : cogsBaseVal.divide(invRate, 2, RoundingMode.HALF_UP);

                            if (cogsBaseVal.compareTo(BigDecimal.ZERO) > 0) {
                                Long cogsAcc = item.getCogsAccountId();
                                if (cogsAcc == null) {
                                    cogsAcc = accountRepository.findByCompanyIdAndCode(companyId, "5100")
                                            .or(() -> accountRepository.findByCompanyIdAndCode(companyId, "5000"))
                                            .map(Account::getId)
                                            .orElse(line.getAccountId());
                                }

                                Long invAcc = item.getInventoryAccountId();
                                if (invAcc == null) {
                                    invAcc = accountRepository.findByCompanyIdAndCode(companyId, "1300")
                                            .map(Account::getId)
                                            .orElse(line.getAccountId());
                                }

                                journalLines.add(new JournalLineRequest(
                                        invAcc,
                                        line.getCostCenterId(),
                                        "Inventory Return (" + item.getSku() + ") - " + invoice.getInvoiceNo(),
                                        cogsTxVal,
                                        BigDecimal.ZERO,
                                        null,
                                        null,
                                        cogsBaseVal,
                                        BigDecimal.ZERO
                                ));

                                journalLines.add(new JournalLineRequest(
                                        cogsAcc,
                                        line.getCostCenterId(),
                                        "COGS Reversal (" + item.getSku() + ") - " + invoice.getInvoiceNo(),
                                        BigDecimal.ZERO,
                                        cogsTxVal,
                                        null,
                                        null,
                                        BigDecimal.ZERO,
                                        cogsBaseVal
                                ));
                            }
                        }
                    });
                }
            }

            journalLines.add(new JournalLineRequest(
                    customer.getArAccountId(),
                    null,
                    "AR - Credit Note #" + invoice.getInvoiceNo(),
                    BigDecimal.ZERO,
                    invoice.getTotal(),
                    PartyType.CUSTOMER,
                    customer.getId()
            ));
        }

        JournalSourceType sourceType = (invoice.getDocType() == InvoiceDocType.INVOICE)
                ? JournalSourceType.INVOICE : JournalSourceType.CREDIT_NOTE;

        SourceDocumentPostingRequest postingRequest = new SourceDocumentPostingRequest(
                sourceType,
                invoice.getId(),
                invoice.getInvoiceDate(),
                invoice.getInvoiceNo(),
                (invoice.getDocType() == InvoiceDocType.INVOICE ? "Sales Invoice " : "Credit Note ") + invoice.getInvoiceNo() + " - " + customer.getName(),
                invoice.getCurrencyCode(),
                invoice.getExchangeRate(),
                journalLines
        );

        JournalEntryDto postedJournal = postingService.postDocument(postingRequest);
        invoice.setJournalEntryId(postedJournal.id());

        Invoice saved = invoiceRepository.save(invoice);

        if (customer.getEmail() != null && !customer.getEmail().isBlank()) {
            try {
                Company company = companyRepository.findById(companyId).orElse(null);
                String companyName = company != null ? company.getLegalName() : "FinLedger";
                byte[] pdfBytes = generateInvoicePdf(saved.getId());
                String docLabel = (saved.getDocType() == InvoiceDocType.INVOICE) ? "Tax Invoice" : "Credit Note";
                String filename = saved.getInvoiceNo() + ".pdf";
                String subject = docLabel + " #" + saved.getInvoiceNo() + " from " + companyName;
                String bodyHtml = "<p>Dear " + customer.getName() + ",</p>" +
                        "<p>Please find attached " + docLabel.toLowerCase() + " <b>#" + saved.getInvoiceNo() + "</b> for <b>" +
                        saved.getTotal() + " " + saved.getCurrencyCode() + "</b>.</p>" +
                        "<p>Thank you for your business.<br/>" + companyName + "</p>";
                mailService.sendEmailWithAttachment(customer.getEmail(), subject, bodyHtml, filename, pdfBytes);
            } catch (Exception e) {
                log.warn("Failed to dispatch invoice email for {}: {}", saved.getInvoiceNo(), e.getMessage());
            }
        }

        return mapToDtoWithCustomer(saved, customer);
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('INVOICE_VOID')")
    public InvoiceDto voidInvoice(Long id, String reason) {
        Long companyId = CurrentUser.getCompanyId();

        Invoice invoice = invoiceRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Invoice not found with id: " + id));

        if (invoice.getStatus() == InvoiceStatus.VOID) {
            throw new BusinessException("ALREADY_VOID", "Invoice is already void");
        }

        if (invoice.getZatcaStatus() == ZatcaStatus.CLEARED
                || invoice.getZatcaStatus() == ZatcaStatus.REPORTED
                || invoice.getZatcaStatus() == ZatcaStatus.WARNING
                || invoice.getZatcaStatus() == ZatcaStatus.PENDING_RECONCILIATION) {
            throw new BusinessException("ZATCA_VOID_FORBIDDEN",
                    "Cannot void a ZATCA-submitted or pending-reconciliation document. Issue a Credit Note (381) instead.");
        }

        if (invoice.getStatus() == InvoiceStatus.DRAFT) {
            if (invoice.getQuotationId() != null && invoice.getDeliveryNoteId() == null) {
                if (stockBalanceRepository != null) {
                    for (InvoiceLine line : invoice.getLines()) {
                        if (line.getItemId() != null) {
                            itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).ifPresent(item -> {
                                if (item.getItemType() == ItemType.INVENTORY) {
                                    Long whId = resolveWarehouseId(companyId, line.getWarehouseId());
                                    stockBalanceRepository.findByItemIdAndWarehouseIdWithLock(item.getId(), whId)
                                            .ifPresent(balance -> {
                                                BigDecimal curRes = balance.getQtyReserved() != null
                                                        ? balance.getQtyReserved() : BigDecimal.ZERO;
                                                BigDecimal rel = line.getQuantity() != null
                                                        ? line.getQuantity() : BigDecimal.ZERO;
                                                BigDecimal updated = curRes.subtract(rel);
                                                balance.setQtyReserved(updated.compareTo(BigDecimal.ZERO) > 0 ? updated : BigDecimal.ZERO);
                                                stockBalanceRepository.save(balance);
                                            });
                                }
                            });
                        }
                    }
                }
                if (quotationRepository != null) {
                    quotationRepository.findByCompanyIdAndId(companyId, invoice.getQuotationId())
                            .ifPresent(q -> {
                                q.setStatus(QuotationStatus.SENT);
                                q.setInvoiceId(null);
                                quotationRepository.save(q);
                            });
                }
            }
            unlinkDeliveryNoteOnVoid(companyId, invoice);
            invoice.setStatus(InvoiceStatus.VOID);
            Invoice saved = invoiceRepository.save(invoice);
            return mapToDtoWithCustomer(saved, null);
        }

        if (invoice.getAmountPaid().compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessException("CANNOT_VOID_PAID_INVOICE",
                    "Cannot void an invoice with payments or applied credit notes (amount paid: "
                            + invoice.getAmountPaid() + "). Void receipts or unapply credit notes first.");
        }

        LocalDate reversalDate = LocalDate.now();
        if (invoice.getJournalEntryId() != null) {
            postingService.reverseJournalEntry(invoice.getJournalEntryId(),
                    "Voiding " + invoice.getDocType() + " " + invoice.getInvoiceNo() + (reason != null ? ": " + reason : ""));
        }

        // Reverse stock movements if inventory items were sold or restocked (using GL reversal date)
        if (invoice.getDocType() == InvoiceDocType.INVOICE && invoice.getDeliveryNoteId() == null) {
            for (InvoiceLine line : invoice.getLines()) {
                if (line.getItemId() != null) {
                    itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).ifPresent(item -> {
                        if (item.getItemType() == ItemType.INVENTORY) {
                            Long whId = resolveWarehouseId(companyId, line.getWarehouseId());
                            BigDecimal cost = line.getUnitCost() != null ? line.getUnitCost() : BigDecimal.ZERO;
                            stockService.receiveStock(
                                    companyId,
                                    item.getId(),
                                    whId,
                                    line.getQuantity(),
                                    cost,
                                    MovementType.SALE_RETURN,
                                    StockSourceType.INVOICE,
                                    invoice.getId(),
                                    line.getId(),
                                    null,
                                    reversalDate
                            );
                        }
                    });
                }
            }
        } else if (invoice.getDocType() == InvoiceDocType.CREDIT_NOTE
                && Boolean.TRUE.equals(invoice.getRestockInventory())) {
            for (InvoiceLine line : invoice.getLines()) {
                if (line.getItemId() != null) {
                    itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).ifPresent(item -> {
                        if (item.getItemType() == ItemType.INVENTORY) {
                            Long whId = resolveWarehouseId(companyId, line.getWarehouseId());
                            stockService.issueStock(
                                    companyId,
                                    item.getId(),
                                    whId,
                                    line.getQuantity(),
                                    MovementType.SALE,
                                    StockSourceType.INVOICE,
                                    invoice.getId(),
                                    line.getId(),
                                    null,
                                    BigDecimal.ZERO,
                                    reversalDate
                            );
                        }
                    });
                }
            }
        }

        unlinkDeliveryNoteOnVoid(companyId, invoice);
        invoice.setStatus(InvoiceStatus.VOID);
        invoice.setBalanceDue(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));

        Invoice saved = invoiceRepository.save(invoice);
        Customer customer = customerRepository.findByCompanyIdAndId(companyId, invoice.getCustomerId()).orElse(null);
        return mapToDtoWithCustomer(saved, customer);
    }

    private DeliveryNote validateDeliveryNoteForInvoice(
            Long companyId,
            Invoice invoice,
            InvoiceRequest request,
            Long customerId) {
        if (invoice.getDocType() != InvoiceDocType.INVOICE) {
            throw new BusinessException("DELIVERY_NOTE_INVALID_DOC_TYPE",
                    "Only sales invoices can be linked to a Delivery Note.");
        }
        if (deliveryNoteRepository == null) {
            throw new IllegalStateException("DeliveryNoteRepository is not configured");
        }
        DeliveryNote dn = deliveryNoteRepository.findByCompanyIdAndIdForUpdate(companyId, request.deliveryNoteId())
                .orElseThrow(() -> new BusinessException("DELIVERY_NOTE_NOT_FOUND",
                        "Delivery note not found with id: " + request.deliveryNoteId()));
        if (dn.getInvoiceId() != null || dn.getStatus() == DeliveryNoteStatus.INVOICED) {
            throw new BusinessException("DELIVERY_NOTE_ALREADY_INVOICED",
                    "Delivery note " + dn.getDeliveryNo() + " has already been invoiced.");
        }
        if (dn.getStatus() != DeliveryNoteStatus.DISPATCHED) {
            throw new BusinessException("DELIVERY_NOTE_NOT_DISPATCHED",
                    "Delivery note " + dn.getDeliveryNo() + " must be DISPATCHED before invoicing. Current status: " + dn.getStatus());
        }
        if (!java.util.Objects.equals(dn.getCustomerId(), customerId)) {
            throw new BusinessException("DELIVERY_NOTE_CUSTOMER_MISMATCH",
                    "Invoice customer does not match Delivery Note customer.");
        }
        if (dn.getQuotationId() != null) {
            if (request.quotationId() != null && !java.util.Objects.equals(request.quotationId(), dn.getQuotationId())) {
                throw new BusinessException("DELIVERY_NOTE_QUOTATION_MISMATCH",
                        "Invoice quotation does not match Delivery Note quotation.");
            }
            if (invoice.getQuotationId() == null) {
                invoice.setQuotationId(dn.getQuotationId());
            }
        }
        List<DeliveryNoteLine> dnLines = dn.getLines();
        List<InvoiceLineRequest> reqLines = request.lines();
        if (dnLines == null || reqLines == null || dnLines.size() != reqLines.size()) {
            throw new BusinessException("DELIVERY_NOTE_LINES_MISMATCH",
                    "Invoice lines must match Delivery Note lines.");
        }
        for (int i = 0; i < dnLines.size(); i++) {
            DeliveryNoteLine dnLine = dnLines.get(i);
            InvoiceLineRequest reqLine = reqLines.get(i);
            if (!java.util.Objects.equals(dnLine.getItemId(), reqLine.itemId())
                    || reqLine.quantity() == null
                    || dnLine.getQuantity() == null
                    || dnLine.getQuantity().compareTo(reqLine.quantity()) != 0) {
                throw new BusinessException("DELIVERY_NOTE_LINES_MISMATCH",
                        "Invoice line items and quantities must match Delivery Note lines.");
            }
        }
        return dn;
    }

    private void claimDeliveryNoteForInvoice(Long companyId, DeliveryNote dn, Long invoiceId) {
        int claimed = deliveryNoteRepository.claimForInvoice(
                companyId,
                dn.getId(),
                invoiceId,
                DeliveryNoteStatus.DISPATCHED,
                DeliveryNoteStatus.INVOICED);
        if (claimed == 0) {
            throw new BusinessException("DELIVERY_NOTE_ALREADY_INVOICED",
                    "Delivery note " + dn.getDeliveryNo() + " has already been invoiced.");
        }
        dn.setStatus(DeliveryNoteStatus.INVOICED);
        dn.setInvoiceId(invoiceId);
        if (dn.getQuotationId() != null && quotationRepository != null) {
            quotationRepository.findByCompanyIdAndId(companyId, dn.getQuotationId())
                    .ifPresent(q -> {
                        q.setStatus(QuotationStatus.INVOICED);
                        q.setInvoiceId(invoiceId);
                        quotationRepository.save(q);
                    });
        }
    }

    private void unlinkDeliveryNoteOnVoid(Long companyId, Invoice invoice) {
        if (invoice.getDeliveryNoteId() == null) return;
        if (deliveryNoteRepository != null) {
            deliveryNoteRepository.findByCompanyIdAndId(companyId, invoice.getDeliveryNoteId())
                    .ifPresent(dn -> {
                        dn.setStatus(DeliveryNoteStatus.DISPATCHED);
                        dn.setInvoiceId(null);
                        deliveryNoteRepository.save(dn);
                    });
        }
        if (invoice.getQuotationId() != null && quotationRepository != null) {
            quotationRepository.findByCompanyIdAndId(companyId, invoice.getQuotationId())
                    .ifPresent(q -> {
                        q.setStatus(QuotationStatus.ACCEPTED);
                        q.setInvoiceId(null);
                        quotationRepository.save(q);
                    });
        }
        // Clear delivery_note_id so uk_invoices_company_delivery_note permits re-invoicing the DN
        invoice.setDeliveryNoteId(null);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('INVOICE_VIEW')")
    public byte[] generateInvoicePdf(Long id) {
        Long companyId = CurrentUser.getCompanyId();

        Invoice invoice = invoiceRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Invoice not found with id: " + id));

        Customer customer = customerRepository.findByCompanyIdAndId(companyId, invoice.getCustomerId())
                .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND", "Customer not found"));

        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new BusinessException("COMPANY_NOT_FOUND", "Company not found"));

        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            Document document = new Document(PageSize.A4, 36, 36, 36, 46);
            PdfWriter writer = PdfWriter.getInstance(document, baos);
            boolean isCreditNote = invoice.getDocType() == InvoiceDocType.CREDIT_NOTE;
            boolean isSimplified = invoice.getZatcaInvoiceType() == ZatcaInvoiceType.SIMPLIFIED;
            String docTitle = isCreditNote
                    ? "CREDIT NOTE"
                    : (isSimplified ? "SIMPLIFIED TAX INVOICE" : "TAX INVOICE");
            String docTitleAr = isCreditNote
                    ? "إشعار دائن"
                    : (isSimplified ? "فاتورة ضريبية مبسطة" : "فاتورة ضريبية");
            writer.setPageEvent(new PdfCellRenderers.FinLedgerPageFooterEvent(
                    company.getLegalName(), docTitle + " #" + invoice.getInvoiceNo()));
            document.open();

            PdfBrandingHeaderBuilder.addCenteredLogoHeader(
                    document,
                    company,
                    fileStorageService
            );

            PdfBillingHelper.addBilingualTitleBanner(document, docTitle, invoice.getInvoiceNo(), docTitleAr);

            List<PdfBillingHelper.BilingualMetaRow> billToRows = new ArrayList<>();
            billToRows.add(new PdfBillingHelper.BilingualMetaRow("Customer", "العميل", customer.getName() + " (" + customer.getCode() + ")"));
            if (customer.getTrn() != null && !customer.getTrn().isBlank()) {
                billToRows.add(new PdfBillingHelper.BilingualMetaRow("VAT Number", "الرقم الضريبي", customer.getTrn()));
            }
            if (customer.getBillingAddress() != null && !customer.getBillingAddress().isBlank()) {
                billToRows.add(new PdfBillingHelper.BilingualMetaRow("Address", "العنوان", customer.getBillingAddress()));
            }
            if (customer.getEmail() != null && !customer.getEmail().isBlank()) {
                billToRows.add(new PdfBillingHelper.BilingualMetaRow("Email", "البريد الإلكتروني", customer.getEmail()));
            }
            if (customer.getPhone() != null && !customer.getPhone().isBlank()) {
                billToRows.add(new PdfBillingHelper.BilingualMetaRow("Phone", "الهاتف", customer.getPhone()));
            }

            String dateLabel = isCreditNote ? "Credit Note Date" : "Invoice Date";
            String dateLabelAr = isCreditNote ? "تاريخ الإشعار الدائن" : "تاريخ الفاتورة";
            String detailsTitle = isCreditNote ? "CREDIT NOTE DETAILS" : "INVOICE DETAILS";
            String detailsTitleAr = isCreditNote ? "تفاصيل الإشعار الدائن" : "تفاصيل الفاتورة";
            List<PdfBillingHelper.BilingualMetaRow> metaRows = new ArrayList<>();
            metaRows.add(new PdfBillingHelper.BilingualMetaRow(dateLabel, dateLabelAr, FinLedgerPdfTheme.fmtDate(invoice.getInvoiceDate())));
            metaRows.add(new PdfBillingHelper.BilingualMetaRow("Due Date", "تاريخ الاستحقاق", FinLedgerPdfTheme.fmtDate(invoice.getDueDate())));
            metaRows.add(new PdfBillingHelper.BilingualMetaRow("Currency", "العملة", invoice.getCurrencyCode()));
            if (isCreditNote && invoice.getOriginalInvoiceNo() != null && !invoice.getOriginalInvoiceNo().isBlank()) {
                metaRows.add(new PdfBillingHelper.BilingualMetaRow("Original Invoice", "الفاتورة الأصلية", invoice.getOriginalInvoiceNo()));
            }
            if (isCreditNote && invoice.getReturnReason() != null && !invoice.getReturnReason().isBlank()) {
                metaRows.add(new PdfBillingHelper.BilingualMetaRow("Return Reason", "سبب الإرجاع", invoice.getReturnReason()));
            }
            metaRows.add(new PdfBillingHelper.BilingualMetaRow("Balance Due", "الرصيد المستحق", FinLedgerPdfTheme.fmtMoney(invoice.getBalanceDue()) + " " + invoice.getCurrencyCode()));
            PdfBillingHelper.addBilingualTwoColumnMetaCards(
                    document, "BILL TO", "فاتورة إلى", billToRows, detailsTitle, detailsTitleAr, metaRows);

            PdfPTable table = new PdfPTable(9);
            table.setWidthPercentage(100);
            table.setWidths(new float[]{4f, 20f, 17f, 7f, 10f, 7f, 8f, 11f, 16f});
            table.setHeaderRows(1);

            PdfBillingHelper.addZatcaLineTableHeaders(
                    table,
                    new String[]{"#", "ITEM", "DESCRIPTION", "QTY", "UNIT PRICE", "DISC %", "VAT %", "VAT", "TOTAL (" + invoice.getCurrencyCode() + ")"},
                    new String[]{"", "الصنف", "الوصف", "الكمية", "سعر الوحدة", "الخصم", "نسبة الضريبة", "قيمة الضريبة", "المجموع بدون ضريبة"},
                    new int[]{Element.ALIGN_CENTER, Element.ALIGN_LEFT, Element.ALIGN_LEFT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT}
            );

            Map<Long, BigDecimal> taxRateCache = new java.util.HashMap<>();
            java.util.Set<BigDecimal> distinctPositiveRates = new java.util.LinkedHashSet<>();
            int rowIdx = 0;
            for (InvoiceLine line : invoice.getLines()) {
                boolean shaded = (rowIdx++ % 2 == 1);
                String itemNameEn = null;
                String itemNameAr = null;
                if (line.getItemId() != null) {
                    Item item = itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).orElse(null);
                    if (item != null) {
                        itemNameEn = item.getName();
                        itemNameAr = item.getNameAr();
                    }
                }
                if (itemNameEn == null || itemNameEn.isBlank()) {
                    itemNameEn = line.getDescription();
                }

                table.addCell(PdfBillingHelper.zatcaGridBodyCell(String.valueOf(line.getLineNo()), FinLedgerPdfTheme.FONT_META, Element.ALIGN_CENTER, shaded));
                table.addCell(PdfBillingHelper.zatcaBilingualItemCell(itemNameEn, itemNameAr, shaded));
                table.addCell(PdfBillingHelper.zatcaGridBodyCell(line.getDescription(), FinLedgerPdfTheme.FONT_BODY, Element.ALIGN_LEFT, shaded));
                table.addCell(PdfBillingHelper.zatcaGridBodyCell(FinLedgerPdfTheme.fmtQty(line.getQuantity()), FinLedgerPdfTheme.FONT_BODY, Element.ALIGN_RIGHT, shaded));
                table.addCell(PdfBillingHelper.zatcaGridBodyCell(FinLedgerPdfTheme.fmtMoney(line.getUnitPrice()), FinLedgerPdfTheme.FONT_BODY, Element.ALIGN_RIGHT, shaded));
                BigDecimal discPct = line.getDiscountPct() != null ? line.getDiscountPct() : BigDecimal.ZERO;
                table.addCell(PdfBillingHelper.zatcaGridBodyCell(
                        FinLedgerPdfTheme.fmtQty(discPct) + "%",
                        FinLedgerPdfTheme.FONT_BODY, Element.ALIGN_RIGHT, shaded));

                BigDecimal vatRatePct = BigDecimal.ZERO;
                if (line.getTaxRateId() != null) {
                    vatRatePct = taxRateCache.computeIfAbsent(line.getTaxRateId(), trId ->
                            taxRateRepository.findByCompanyIdAndId(companyId, trId)
                                    .map(TaxRate::getRate)
                                    .orElse(BigDecimal.ZERO));
                }
                if (vatRatePct.compareTo(BigDecimal.ZERO) > 0) {
                    distinctPositiveRates.add(vatRatePct.stripTrailingZeros());
                }
                table.addCell(PdfBillingHelper.zatcaGridBodyCell(
                        FinLedgerPdfTheme.fmtQty(vatRatePct) + "%",
                        FinLedgerPdfTheme.FONT_BODY, Element.ALIGN_RIGHT, shaded));

                table.addCell(PdfBillingHelper.zatcaGridBodyCell(FinLedgerPdfTheme.fmtMoney(line.getTaxAmount()), FinLedgerPdfTheme.FONT_BODY, Element.ALIGN_RIGHT, shaded));
                BigDecimal lineExclVat = line.getLineTotal().subtract(
                        line.getTaxAmount() != null ? line.getTaxAmount() : BigDecimal.ZERO);
                table.addCell(PdfBillingHelper.zatcaGridBodyCell(FinLedgerPdfTheme.fmtMoney(lineExclVat), FinLedgerPdfTheme.FONT_BODY_BOLD, Element.ALIGN_RIGHT, shaded));
            }
            document.add(table);

            String ccy = invoice.getCurrencyCode();
            String vatSummaryEn = distinctPositiveRates.size() == 1
                    ? "VAT (" + FinLedgerPdfTheme.fmtQty(distinctPositiveRates.iterator().next()) + "%)"
                    : "VAT Amount";
            List<PdfBillingHelper.BilingualTotalsRow> totalRows = new ArrayList<>();
            totalRows.add(new PdfBillingHelper.BilingualTotalsRow("Subtotal (Excl. VAT)", "المجموع الفرعي بدون ضريبة", FinLedgerPdfTheme.fmtMoney(invoice.getSubtotal()) + " " + ccy, false, false));
            if (invoice.getDiscountTotal() != null && invoice.getDiscountTotal().compareTo(BigDecimal.ZERO) > 0) {
                totalRows.add(new PdfBillingHelper.BilingualTotalsRow("Discount", "الخصم", "-" + FinLedgerPdfTheme.fmtMoney(invoice.getDiscountTotal()) + " " + ccy, false, false));
            }
            totalRows.add(new PdfBillingHelper.BilingualTotalsRow(vatSummaryEn, "قيمة الضريبة", FinLedgerPdfTheme.fmtMoney(invoice.getTaxTotal()) + " " + ccy, false, false));
            totalRows.add(new PdfBillingHelper.BilingualTotalsRow("Grand Total (Incl. VAT)", "المجموع شامل الضريبة", FinLedgerPdfTheme.fmtMoney(invoice.getTotal()) + " " + ccy, true, true));
            totalRows.add(new PdfBillingHelper.BilingualTotalsRow("Amount Paid", "المبلغ المدفوع", FinLedgerPdfTheme.fmtMoney(invoice.getAmountPaid()) + " " + ccy, false, false));
            totalRows.add(new PdfBillingHelper.BilingualTotalsRow("Balance Due", "الرصيد المستحق", FinLedgerPdfTheme.fmtMoney(invoice.getBalanceDue()) + " " + ccy, true, true));
            Image qrImage = buildZatcaQrImage(invoice.getZatcaQrCode());
            PdfBillingHelper.addBilingualTotalsCard(
                    document,
                    totalRows,
                    qrImage,
                    qrImage != null ? "ZATCA Phase 2 E-Invoice QR" : null
            );

            PdfBillingHelper.addBilingualNotesBox(
                    document,
                    "AMOUNT IN WORDS",
                    "المبلغ كتابةً",
                    com.backend.finledger.common.pdf.AmountInWords.toWords(invoice.getTotal(), ccy),
                    com.backend.finledger.common.pdf.AmountInWords.toArabicWords(invoice.getTotal(), ccy),
                    true
            );

            document.close();
            return baos.toByteArray();
        } catch (Exception ex) {
            throw new BusinessException("PDF_GENERATION_FAILED", "Failed to generate invoice PDF: " + ex.getMessage());
        }
    }

    private Image buildZatcaQrImage(String qrPayload) {
        if (qrPayload == null || qrPayload.isBlank()) {
            return null;
        }
        try (ByteArrayOutputStream qrOut = new ByteArrayOutputStream()) {
            QRCodeWriter writer = new QRCodeWriter();
            BitMatrix matrix = writer.encode(qrPayload, BarcodeFormat.QR_CODE, 160, 160);
            MatrixToImageWriter.writeToStream(matrix, "PNG", qrOut);
            return Image.getInstance(qrOut.toByteArray());
        } catch (Exception ex) {
            log.warn("Failed to render ZATCA QR code on invoice PDF: {}", ex.getMessage());
            return null;
        }
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('INVOICE_VIEW')")
    public List<ReturnableInvoiceLineDto> getReturnableLines(Long originalInvoiceId) {
        Long companyId = CurrentUser.getCompanyId();
        Invoice original = invoiceRepository.findByCompanyIdAndId(companyId, originalInvoiceId)
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Invoice not found with id: " + originalInvoiceId));

        if (original.getDocType() != InvoiceDocType.INVOICE
                || original.getStatus() == InvoiceStatus.DRAFT
                || original.getStatus() == InvoiceStatus.VOID) {
            throw new BusinessException("INVALID_ORIGINAL_INVOICE",
                    "Credit notes can only be created against a posted sales invoice.");
        }

        Map<Long, BigDecimal> creditedMap = getCreditedQuantityMap(companyId, originalInvoiceId, null);
        List<ReturnableInvoiceLineDto> result = new ArrayList<>();
        for (InvoiceLine line : original.getLines()) {
            BigDecimal origQty = line.getQuantity() != null ? line.getQuantity() : BigDecimal.ZERO;
            BigDecimal creditedQty = creditedMap.getOrDefault(line.getId(), BigDecimal.ZERO);
            BigDecimal remainingQty = origQty.subtract(creditedQty);
            if (remainingQty.compareTo(BigDecimal.ZERO) < 0) {
                remainingQty = BigDecimal.ZERO;
            }
            result.add(new ReturnableInvoiceLineDto(
                    line.getId(),
                    line.getLineNo(),
                    line.getItemId(),
                    line.getDescription(),
                    origQty,
                    creditedQty,
                    remainingQty,
                    line.getUnitPrice(),
                    line.getDiscountPct(),
                    line.getTaxRateId(),
                    line.getAccountId(),
                    line.getWarehouseId(),
                    line.getUnitCost(),
                    line.getCostCenterId()
            ));
        }
        return result;
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('INVOICE_SEND')")
    public InvoiceDto refundCreditNote(Long creditNoteId, RefundCreditNoteRequest request) {
        Long companyId = CurrentUser.getCompanyId();

        if (bankAccountRepository == null || creditNoteRefundRepository == null) {
            throw new BusinessException("REFUND_NOT_CONFIGURED", "Refund repositories are not available.");
        }

        Invoice creditNote = invoiceRepository.findByCompanyIdAndId(companyId, creditNoteId)
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Credit note not found with id: " + creditNoteId));

        if (creditNote.getDocType() != InvoiceDocType.CREDIT_NOTE) {
            throw new BusinessException("NOT_A_CREDIT_NOTE",
                    "Refunds can only be issued against CREDIT_NOTE documents. Document type: " + creditNote.getDocType());
        }

        if (creditNote.getStatus() != InvoiceStatus.SENT && creditNote.getStatus() != InvoiceStatus.PARTIAL) {
            throw new BusinessException("INVALID_STATUS",
                    "Only open posted credit notes (SENT or PARTIAL) can be refunded. Current status: " + creditNote.getStatus());
        }

        BigDecimal amount = request.amount().setScale(2, RoundingMode.HALF_UP);
        BigDecimal balanceDue = creditNote.getBalanceDue() != null ? creditNote.getBalanceDue() : BigDecimal.ZERO;
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("INVALID_AMOUNT", "Refund amount must be greater than zero.");
        }
        if (amount.compareTo(balanceDue) > 0) {
            throw new BusinessException("REFUND_EXCEEDS_BALANCE",
                    "Refund amount (" + amount + ") exceeds remaining credit balance (" + balanceDue + ").");
        }

        BankAccount bankAccount = bankAccountRepository.findByCompanyIdAndId(companyId, request.bankAccountId())
                .orElseThrow(() -> new BusinessException("BANK_ACCOUNT_NOT_FOUND",
                        "Bank / cash account not found with id: " + request.bankAccountId()));
        if (Boolean.FALSE.equals(bankAccount.getIsActive())) {
            throw new BusinessException("BANK_ACCOUNT_INACTIVE",
                    "Selected bank / cash account is inactive: " + bankAccount.getName());
        }
        if (bankAccount.getCurrencyCode() != null && creditNote.getCurrencyCode() != null
                && !bankAccount.getCurrencyCode().equalsIgnoreCase(creditNote.getCurrencyCode())) {
            throw new BusinessException("REFUND_CURRENCY_MISMATCH",
                    "Bank account currency (" + bankAccount.getCurrencyCode()
                            + ") does not match credit note currency (" + creditNote.getCurrencyCode() + ").");
        }

        Customer customer = customerRepository.findByCompanyIdAndId(companyId, creditNote.getCustomerId())
                .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND",
                        "Customer not found with id: " + creditNote.getCustomerId()));

        String refSuffix = (request.reference() != null && !request.reference().isBlank())
                ? " (" + request.reference().trim() + ")" : "";
        List<JournalLineRequest> journalLines = List.of(
                new JournalLineRequest(
                        customer.getArAccountId(),
                        null,
                        "Refund - Credit Note #" + creditNote.getInvoiceNo() + refSuffix,
                        amount,
                        BigDecimal.ZERO,
                        PartyType.CUSTOMER,
                        customer.getId()
                ),
                new JournalLineRequest(
                        bankAccount.getGlAccountId(),
                        null,
                        "Customer Refund - " + customer.getName() + " (#" + creditNote.getInvoiceNo() + ")" + refSuffix,
                        BigDecimal.ZERO,
                        amount,
                        null,
                        null
                )
        );

        SourceDocumentPostingRequest postingRequest = new SourceDocumentPostingRequest(
                JournalSourceType.CREDIT_NOTE,
                creditNote.getId(),
                request.refundDate(),
                creditNote.getInvoiceNo(),
                "Refund for Credit Note " + creditNote.getInvoiceNo() + " - " + customer.getName() + refSuffix,
                creditNote.getCurrencyCode(),
                creditNote.getExchangeRate(),
                journalLines
        );

        JournalEntryDto postedJe = postingService.postDocument(postingRequest);

        CreditNoteRefund refund = new CreditNoteRefund();
        refund.setCompanyId(companyId);
        refund.setCreditNoteId(creditNote.getId());
        refund.setBankAccountId(bankAccount.getId());
        refund.setJournalEntryId(postedJe.id());
        refund.setRefundDate(request.refundDate());
        refund.setAmount(amount);
        refund.setPaymentMethod(request.paymentMethod());
        refund.setReference(request.reference() != null ? request.reference().trim() : null);
        refund.setNotes(request.notes() != null ? request.notes().trim() : null);
        creditNoteRefundRepository.save(refund);

        BigDecimal prevPaid = creditNote.getAmountPaid() != null ? creditNote.getAmountPaid() : BigDecimal.ZERO;
        BigDecimal newPaid = prevPaid.add(amount).setScale(2, RoundingMode.HALF_UP);
        BigDecimal newBalance = creditNote.getTotal().subtract(newPaid).setScale(2, RoundingMode.HALF_UP);
        if (newBalance.compareTo(BigDecimal.ZERO) < 0) {
            newBalance = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        creditNote.setAmountPaid(newPaid);
        creditNote.setBalanceDue(newBalance);
        creditNote.setStatus(newBalance.compareTo(BigDecimal.ZERO) == 0 ? InvoiceStatus.PAID : InvoiceStatus.PARTIAL);

        Invoice saved = invoiceRepository.save(creditNote);
        return mapToDtoWithCustomer(saved, customer);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('INVOICE_VIEW')")
    public List<CreditNoteRefundDto> getCreditNoteRefunds(Long creditNoteId) {
        Long companyId = CurrentUser.getCompanyId();
        if (creditNoteRefundRepository == null) {
            return List.of();
        }
        invoiceRepository.findByCompanyIdAndId(companyId, creditNoteId)
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Credit note not found with id: " + creditNoteId));

        List<CreditNoteRefund> refunds = creditNoteRefundRepository
                .findByCompanyIdAndCreditNoteIdOrderByRefundDateDescIdDesc(companyId, creditNoteId);
        List<CreditNoteRefundDto> dtos = new ArrayList<>();
        for (CreditNoteRefund r : refunds) {
            String bankName = null;
            if (bankAccountRepository != null) {
                bankName = bankAccountRepository.findByCompanyIdAndId(companyId, r.getBankAccountId())
                        .map(BankAccount::getName)
                        .orElse(null);
            }
            dtos.add(new CreditNoteRefundDto(
                    r.getId(),
                    r.getCreditNoteId(),
                    r.getBankAccountId(),
                    bankName,
                    r.getJournalEntryId(),
                    r.getRefundDate(),
                    r.getAmount(),
                    r.getPaymentMethod(),
                    r.getReference(),
                    r.getNotes()
            ));
        }
        return dtos;
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('INVOICE_SEND')")
    public InvoiceDto applyCreditNote(Long creditNoteId, ApplyCreditNoteRequest request) {
        Long companyId = CurrentUser.getCompanyId();

        if (creditNoteApplicationRepository == null) {
            throw new BusinessException("APPLICATION_NOT_CONFIGURED", "Credit note application repository is not available.");
        }

        Invoice creditNote = invoiceRepository.findByCompanyIdAndId(companyId, creditNoteId)
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Credit note not found with id: " + creditNoteId));

        if (creditNote.getDocType() != InvoiceDocType.CREDIT_NOTE) {
            throw new BusinessException("NOT_A_CREDIT_NOTE",
                    "Only CREDIT_NOTE documents can be applied. Document type: " + creditNote.getDocType());
        }
        if (creditNote.getStatus() != InvoiceStatus.SENT && creditNote.getStatus() != InvoiceStatus.PARTIAL) {
            throw new BusinessException("INVALID_STATUS",
                    "Credit note must be open (SENT or PARTIAL) to apply. Current status: " + creditNote.getStatus());
        }

        Invoice targetInvoice = invoiceRepository.findByCompanyIdAndId(companyId, request.invoiceId())
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Target invoice not found with id: " + request.invoiceId()));

        if (targetInvoice.getDocType() != InvoiceDocType.INVOICE) {
            throw new BusinessException("INVALID_TARGET_DOCUMENT",
                    "Credit note can only be applied to an INVOICE, not " + targetInvoice.getDocType());
        }
        if (targetInvoice.getStatus() != InvoiceStatus.SENT
                && targetInvoice.getStatus() != InvoiceStatus.PARTIAL
                && targetInvoice.getStatus() != InvoiceStatus.OVERDUE) {
            throw new BusinessException("INVALID_INVOICE_STATUS",
                    "Target invoice #" + targetInvoice.getInvoiceNo() + " is not open (status: " + targetInvoice.getStatus() + ").");
        }
        if (!creditNote.getCustomerId().equals(targetInvoice.getCustomerId())) {
            throw new BusinessException("CUSTOMER_MISMATCH",
                    "Credit note and target invoice must belong to the same customer.");
        }
        if (creditNote.getCurrencyCode() != null && targetInvoice.getCurrencyCode() != null
                && !creditNote.getCurrencyCode().equalsIgnoreCase(targetInvoice.getCurrencyCode())) {
            throw new BusinessException("CURRENCY_MISMATCH",
                    "Credit note currency (" + creditNote.getCurrencyCode() + ") does not match invoice currency (" + targetInvoice.getCurrencyCode() + ").");
        }

        BigDecimal amount = request.amount().setScale(2, RoundingMode.HALF_UP);
        BigDecimal cnBalance = creditNote.getBalanceDue() != null ? creditNote.getBalanceDue() : BigDecimal.ZERO;
        BigDecimal invBalance = targetInvoice.getBalanceDue() != null ? targetInvoice.getBalanceDue() : BigDecimal.ZERO;

        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("INVALID_AMOUNT", "Application amount must be greater than zero.");
        }
        if (amount.compareTo(cnBalance) > 0) {
            throw new BusinessException("APPLICATION_EXCEEDS_CREDIT_BALANCE",
                    "Amount (" + amount + ") exceeds remaining credit note balance (" + cnBalance + ").");
        }
        if (amount.compareTo(invBalance) > 0) {
            throw new BusinessException("APPLICATION_EXCEEDS_INVOICE_BALANCE",
                    "Amount (" + amount + ") exceeds invoice #" + targetInvoice.getInvoiceNo() + " balance due (" + invBalance + ").");
        }

        // Update Credit Note balances
        BigDecimal cnPaid = (creditNote.getAmountPaid() != null ? creditNote.getAmountPaid() : BigDecimal.ZERO)
                .add(amount).setScale(2, RoundingMode.HALF_UP);
        BigDecimal cnNewBal = creditNote.getTotal().subtract(cnPaid).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        creditNote.setAmountPaid(cnPaid);
        creditNote.setBalanceDue(cnNewBal);
        creditNote.setStatus(cnNewBal.compareTo(BigDecimal.ZERO) == 0 ? InvoiceStatus.PAID : InvoiceStatus.PARTIAL);

        // Update Target Invoice balances
        BigDecimal invPaid = (targetInvoice.getAmountPaid() != null ? targetInvoice.getAmountPaid() : BigDecimal.ZERO)
                .add(amount).setScale(2, RoundingMode.HALF_UP);
        BigDecimal invNewBal = targetInvoice.getTotal().subtract(invPaid).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        targetInvoice.setAmountPaid(invPaid);
        targetInvoice.setBalanceDue(invNewBal);
        targetInvoice.setStatus(invNewBal.compareTo(BigDecimal.ZERO) == 0 ? InvoiceStatus.PAID : InvoiceStatus.PARTIAL);

        invoiceRepository.save(targetInvoice);
        Invoice savedCn = invoiceRepository.save(creditNote);

        CreditNoteApplication app = new CreditNoteApplication();
        app.setCompanyId(companyId);
        app.setCreditNoteId(creditNote.getId());
        app.setInvoiceId(targetInvoice.getId());
        app.setAppliedDate(request.appliedDate());
        app.setAmount(amount);
        app.setNotes(request.notes() != null ? request.notes().trim() : null);
        creditNoteApplicationRepository.save(app);

        Customer customer = customerRepository.findByCompanyIdAndId(companyId, creditNote.getCustomerId()).orElse(null);
        return mapToDtoWithCustomer(savedCn, customer);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('INVOICE_VIEW')")
    public List<CreditNoteApplicationDto> getCreditNoteApplications(Long documentId) {
        Long companyId = CurrentUser.getCompanyId();
        if (creditNoteApplicationRepository == null) {
            return List.of();
        }
        invoiceRepository.findByCompanyIdAndId(companyId, documentId)
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Document not found with id: " + documentId));

        List<CreditNoteApplication> apps = creditNoteApplicationRepository.findByCompanyIdAndDocumentId(companyId, documentId);
        List<CreditNoteApplicationDto> dtos = new ArrayList<>();
        for (CreditNoteApplication a : apps) {
            String cnNo = invoiceRepository.findByCompanyIdAndId(companyId, a.getCreditNoteId())
                    .map(Invoice::getInvoiceNo).orElse("#" + a.getCreditNoteId());
            String invNo = invoiceRepository.findByCompanyIdAndId(companyId, a.getInvoiceId())
                    .map(Invoice::getInvoiceNo).orElse("#" + a.getInvoiceId());
            dtos.add(new CreditNoteApplicationDto(
                    a.getId(), a.getCreditNoteId(), cnNo, a.getInvoiceId(), invNo,
                    a.getAppliedDate(), a.getAmount(), a.getNotes()
            ));
        }
        return dtos;
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('INVOICE_SEND')")
    public InvoiceDto unapplyCreditNote(Long creditNoteId, Long applicationId) {
        Long companyId = CurrentUser.getCompanyId();
        if (creditNoteApplicationRepository == null) {
            throw new BusinessException("APPLICATION_NOT_CONFIGURED", "Credit note application repository is not available.");
        }

        CreditNoteApplication app = creditNoteApplicationRepository.findByCompanyIdAndId(companyId, applicationId)
                .orElseThrow(() -> new BusinessException("APPLICATION_NOT_FOUND", "Application not found with id: " + applicationId));

        if (!app.getCreditNoteId().equals(creditNoteId) && !app.getInvoiceId().equals(creditNoteId)) {
            throw new BusinessException("APPLICATION_MISMATCH", "Application does not belong to document id: " + creditNoteId);
        }

        Invoice cn = invoiceRepository.findByCompanyIdAndId(companyId, app.getCreditNoteId())
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Credit note not found"));
        Invoice inv = invoiceRepository.findByCompanyIdAndId(companyId, app.getInvoiceId())
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Invoice not found"));

        BigDecimal amt = app.getAmount();
        BigDecimal cnPaid = (cn.getAmountPaid() != null ? cn.getAmountPaid() : BigDecimal.ZERO)
                .subtract(amt).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal cnBal = cn.getTotal().subtract(cnPaid).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        cn.setAmountPaid(cnPaid);
        cn.setBalanceDue(cnBal);
        cn.setStatus(cnPaid.compareTo(BigDecimal.ZERO) > 0 ? InvoiceStatus.PARTIAL : InvoiceStatus.SENT);

        BigDecimal invPaid = (inv.getAmountPaid() != null ? inv.getAmountPaid() : BigDecimal.ZERO)
                .subtract(amt).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal invBal = inv.getTotal().subtract(invPaid).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        inv.setAmountPaid(invPaid);
        inv.setBalanceDue(invBal);
        inv.setStatus(invPaid.compareTo(BigDecimal.ZERO) > 0
                ? InvoiceStatus.PARTIAL
                : (inv.getDueDate() != null && inv.getDueDate().isBefore(LocalDate.now()) ? InvoiceStatus.OVERDUE : InvoiceStatus.SENT));

        invoiceRepository.save(inv);
        Invoice savedCn = invoiceRepository.save(cn);
        creditNoteApplicationRepository.delete(app);

        Invoice returnDoc = savedCn.getId().equals(creditNoteId) ? savedCn : inv;
        Customer customer = customerRepository.findByCompanyIdAndId(companyId, returnDoc.getCustomerId()).orElse(null);
        return mapToDtoWithCustomer(returnDoc, customer);
    }

    private Map<Long, BigDecimal> getCreditedQuantityMap(Long companyId, Long originalInvoiceId, Long excludeInvoiceId) {
        Map<Long, BigDecimal> creditedMap = new HashMap<>();
        List<Object[]> rows = invoiceRepository.sumCreditedQuantitiesByOriginalLine(companyId, originalInvoiceId, excludeInvoiceId);
        if (rows != null) {
            for (Object[] row : rows) {
                if (row != null && row.length >= 2 && row[0] instanceof Long lineId && row[1] != null) {
                    BigDecimal qty = row[1] instanceof BigDecimal bd ? bd : new BigDecimal(row[1].toString());
                    creditedMap.put(lineId, qty);
                }
            }
        }
        return creditedMap;
    }

    private Map<Long, BigDecimal> validateAndBindOriginalInvoice(
            Long companyId, Invoice creditNote, InvoiceRequest request, Long excludeInvoiceId) {
        Invoice original = invoiceRepository.findByCompanyIdAndId(companyId, request.originalInvoiceId())
                .orElseThrow(() -> new BusinessException("ORIGINAL_INVOICE_NOT_FOUND",
                        "Original invoice not found with id: " + request.originalInvoiceId()));

        if (original.getDocType() != InvoiceDocType.INVOICE) {
            throw new BusinessException("INVALID_ORIGINAL_INVOICE",
                    "Credit note must reference an INVOICE, not " + original.getDocType());
        }
        if (original.getStatus() == InvoiceStatus.DRAFT || original.getStatus() == InvoiceStatus.VOID) {
            throw new BusinessException("INVALID_ORIGINAL_INVOICE",
                    "Original invoice must be posted (not DRAFT or VOID). Current status: " + original.getStatus());
        }

        // Bind reference and inherit customer/currency/ZATCA subtype from original invoice
        creditNote.setOriginalInvoiceId(original.getId());
        creditNote.setOriginalInvoiceNo(original.getInvoiceNo());
        creditNote.setCustomerId(original.getCustomerId());
        creditNote.setCurrencyCode(original.getCurrencyCode());
        creditNote.setExchangeRate(original.getExchangeRate());
        if (original.getZatcaInvoiceType() != null) {
            creditNote.setZatcaInvoiceType(original.getZatcaInvoiceType());
        }

        Map<Long, InvoiceLine> originalLinesById = new HashMap<>();
        for (InvoiceLine ol : original.getLines()) {
            originalLinesById.put(ol.getId(), ol);
        }

        Map<Long, BigDecimal> creditedMap = getCreditedQuantityMap(companyId, original.getId(), excludeInvoiceId);
        Map<Long, BigDecimal> requestedByOriginalLine = new HashMap<>();
        Map<Long, BigDecimal> unitCostsByOriginalLine = new HashMap<>();

        for (InvoiceLineRequest lr : request.lines()) {
            if (lr.originalInvoiceLineId() == null) {
                throw new BusinessException("ORIGINAL_LINE_REQUIRED",
                        "When referencing original invoice " + original.getInvoiceNo()
                                + ", every credit note line must reference an original invoice line.");
            }
            InvoiceLine origLine = originalLinesById.get(lr.originalInvoiceLineId());
            if (origLine == null) {
                throw new BusinessException("ORIGINAL_LINE_NOT_FOUND",
                        "Original invoice line " + lr.originalInvoiceLineId() + " does not belong to invoice " + original.getInvoiceNo());
            }
            if (lr.unitPrice() != null && origLine.getUnitPrice() != null
                    && lr.unitPrice().compareTo(origLine.getUnitPrice()) > 0) {
                throw new BusinessException("CREDIT_PRICE_EXCEEDS_ORIGINAL",
                        "Credit note unit price (" + lr.unitPrice() + ") for '" + origLine.getDescription()
                                + "' exceeds original invoice unit price (" + origLine.getUnitPrice() + ").");
            }
            BigDecimal newTotal = requestedByOriginalLine
                    .getOrDefault(origLine.getId(), BigDecimal.ZERO)
                    .add(lr.quantity());
            requestedByOriginalLine.put(origLine.getId(), newTotal);

            BigDecimal alreadyCredited = creditedMap.getOrDefault(origLine.getId(), BigDecimal.ZERO);
            BigDecimal remaining = origLine.getQuantity().subtract(alreadyCredited);
            if (newTotal.compareTo(remaining) > 0) {
                throw new BusinessException("CREDIT_QTY_EXCEEDS_SOLD",
                        "Return quantity (" + newTotal.stripTrailingZeros().toPlainString() + ") for '" + origLine.getDescription()
                                + "' exceeds remaining returnable quantity (" + remaining.stripTrailingZeros().toPlainString()
                                + " of " + origLine.getQuantity().stripTrailingZeros().toPlainString() + " sold).");
            }
            if (origLine.getUnitCost() != null) {
                unitCostsByOriginalLine.put(origLine.getId(), origLine.getUnitCost());
            }
        }
        return unitCostsByOriginalLine;
    }

    private void validateCreditQuantitiesForPosting(Long companyId, Invoice creditNote) {
        Invoice original = invoiceRepository.findByCompanyIdAndId(companyId, creditNote.getOriginalInvoiceId())
                .orElseThrow(() -> new BusinessException("ORIGINAL_INVOICE_NOT_FOUND",
                        "Original invoice not found with id: " + creditNote.getOriginalInvoiceId()));

        Map<Long, InvoiceLine> originalLinesById = new HashMap<>();
        for (InvoiceLine ol : original.getLines()) {
            originalLinesById.put(ol.getId(), ol);
        }
        Map<Long, BigDecimal> creditedMap = getCreditedQuantityMap(companyId, original.getId(), creditNote.getId());
        Map<Long, BigDecimal> currentByOriginalLine = new HashMap<>();

        for (InvoiceLine line : creditNote.getLines()) {
            if (line.getOriginalInvoiceLineId() == null) {
                throw new BusinessException("ORIGINAL_LINE_REQUIRED",
                        "When referencing original invoice " + original.getInvoiceNo()
                                + ", every credit note line must reference an original invoice line.");
            }
            InvoiceLine origLine = originalLinesById.get(line.getOriginalInvoiceLineId());
            if (origLine == null) {
                throw new BusinessException("ORIGINAL_LINE_NOT_FOUND",
                        "Original invoice line " + line.getOriginalInvoiceLineId() + " not found on invoice " + original.getInvoiceNo());
            }
            if (line.getUnitPrice() != null && origLine.getUnitPrice() != null
                    && line.getUnitPrice().compareTo(origLine.getUnitPrice()) > 0) {
                throw new BusinessException("CREDIT_PRICE_EXCEEDS_ORIGINAL",
                        "Credit note unit price (" + line.getUnitPrice() + ") for '" + origLine.getDescription()
                                + "' exceeds original invoice unit price (" + origLine.getUnitPrice() + ").");
            }
            BigDecimal newTotal = currentByOriginalLine
                    .getOrDefault(origLine.getId(), BigDecimal.ZERO)
                    .add(line.getQuantity());
            currentByOriginalLine.put(origLine.getId(), newTotal);

            BigDecimal remaining = origLine.getQuantity().subtract(creditedMap.getOrDefault(origLine.getId(), BigDecimal.ZERO));
            if (newTotal.compareTo(remaining) > 0) {
                throw new BusinessException("CREDIT_QTY_EXCEEDS_SOLD",
                        "Return quantity (" + newTotal.stripTrailingZeros().toPlainString() + ") for '" + origLine.getDescription()
                                + "' exceeds remaining returnable quantity (" + remaining.stripTrailingZeros().toPlainString() + ").");
            }
        }

        BigDecimal alreadyCreditedAmt = invoiceRepository.sumCreditedAmountByOriginalInvoice(
                companyId, original.getId(), creditNote.getId());
        if (alreadyCreditedAmt == null) {
            alreadyCreditedAmt = BigDecimal.ZERO;
        }
        BigDecimal currentTotal = creditNote.getTotal() != null ? creditNote.getTotal() : BigDecimal.ZERO;
        BigDecimal origTotal = original.getTotal() != null ? original.getTotal() : BigDecimal.ZERO;
        if (alreadyCreditedAmt.add(currentTotal).compareTo(origTotal) > 0) {
            throw new BusinessException("CREDIT_AMOUNT_EXCEEDS_ORIGINAL",
                    "Cumulative credited amount (" + alreadyCreditedAmt.add(currentTotal)
                            + ") exceeds original invoice total (" + origTotal + ").");
        }
    }

    private void populateAndCalculateLines(Invoice invoice, List<InvoiceLineRequest> lineRequests, Long companyId) {
        populateAndCalculateLines(invoice, lineRequests, companyId, Map.of());
    }

    private void populateAndCalculateLines(Invoice invoice, List<InvoiceLineRequest> lineRequests, Long companyId,
                                           Map<Long, BigDecimal> originalUnitCosts) {
        short lineNo = 1;
        List<TaxCalculator.CalculatedLine> calculatedLines = new ArrayList<>();

        for (InvoiceLineRequest lr : lineRequests) {
            Account account = accountRepository.findByCompanyIdAndId(companyId, lr.accountId())
                    .orElseThrow(() -> new BusinessException("ACCOUNT_NOT_FOUND", "Account not found for id: " + lr.accountId()));
            if (Boolean.FALSE.equals(account.getIsActive())) {
                throw new BusinessException("ACCOUNT_INACTIVE", "Cannot select inactive account: " + account.getCode());
            }
            if (Boolean.TRUE.equals(account.getIsGroup())) {
                throw new BusinessException("GROUP_ACCOUNT_NOT_ALLOWED", "Cannot post to group account: " + account.getCode());
            }

            BigDecimal taxRateValue = BigDecimal.ZERO;
            if (lr.taxRateId() != null) {
                TaxRate taxRate = taxRateRepository.findByCompanyIdAndId(companyId, lr.taxRateId())
                        .orElseThrow(() -> new BusinessException("TAX_RATE_NOT_FOUND", "Tax rate not found for id: " + lr.taxRateId()));
                if (Boolean.FALSE.equals(taxRate.getIsActive())) {
                    throw new BusinessException("TAX_RATE_INACTIVE", "Tax rate is inactive: " + taxRate.getCode());
                }
                taxRateValue = taxRate.getRate();
            }

            TaxCalculator.CalculatedLine calc = taxCalculator.calculateLine(
                    lr.quantity(),
                    lr.unitPrice(),
                    lr.discountPct(),
                    taxRateValue
            );
            calculatedLines.add(calc);

            if (lr.warehouseId() != null) {
                warehouseRepository.findByCompanyIdAndId(companyId, lr.warehouseId())
                        .orElseThrow(() -> new BusinessException("WAREHOUSE_NOT_FOUND", "Warehouse not found for id: " + lr.warehouseId()));
            }
            if (lr.itemId() != null) {
                itemRepository.findByCompanyIdAndId(companyId, lr.itemId())
                        .orElseThrow(() -> new BusinessException("ITEM_NOT_FOUND", "Item not found for id: " + lr.itemId()));
            }

            InvoiceLine line = new InvoiceLine();
            line.setLineNo(lineNo++);
            line.setItemId(lr.itemId());
            line.setDescription(lr.description());
            line.setQuantity(lr.quantity());
            line.setUnitPrice(lr.unitPrice().setScale(2, RoundingMode.HALF_UP));
            line.setDiscountPct(lr.discountPct() != null ? lr.discountPct().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO.setScale(2));
            line.setTaxRateId(lr.taxRateId());
            line.setTaxAmount(calc.taxAmount());
            line.setLineTotal(calc.lineTotal());
            line.setAccountId(lr.accountId());
            line.setWarehouseId(lr.warehouseId());
            line.setCostCenterId(lr.costCenterId());
            line.setOriginalInvoiceLineId(lr.originalInvoiceLineId());
            if (lr.originalInvoiceLineId() != null && originalUnitCosts.containsKey(lr.originalInvoiceLineId())) {
                line.setUnitCost(originalUnitCosts.get(lr.originalInvoiceLineId()));
            }

            invoice.addLine(line);
        }

        TaxCalculator.CalculatedDocumentTotals totals = taxCalculator.calculateDocumentTotals(calculatedLines);
        invoice.setSubtotal(totals.subtotal());
        invoice.setDiscountTotal(totals.discountTotal());
        invoice.setTaxTotal(totals.taxTotal());
        invoice.setTotal(totals.grandTotal());
        invoice.setAmountPaid(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        invoice.setBalanceDue(totals.grandTotal());
    }

    private Long resolveWarehouseId(Long companyId, Long requestedWarehouseId) {
        if (requestedWarehouseId != null) {
            return requestedWarehouseId;
        }
        return warehouseRepository.findFirstByCompanyIdAndIsDefaultTrue(companyId)
                .or(() -> warehouseRepository.findFirstByCompanyIdAndIsActiveTrueOrderByIdAsc(companyId))
                .map(Warehouse::getId)
                .orElseThrow(() -> new BusinessException("WAREHOUSE_REQUIRED",
                        "No warehouse configured for company. Please create a default warehouse."));
    }

    private BigDecimal resolveExchangeRate(Long companyId, String currency, String baseCurrency,
                                             LocalDate txnDate, BigDecimal requestedRate) {
        if (requestedRate != null && requestedRate.compareTo(BigDecimal.ZERO) > 0) {
            return requestedRate.setScale(6, RoundingMode.HALF_UP);
        }
        if (currency == null || baseCurrency == null || currency.equalsIgnoreCase(baseCurrency)) {
            return BigDecimal.ONE.setScale(6, RoundingMode.HALF_UP);
        }
        if (exchangeRateRepository == null) {
            return BigDecimal.ONE.setScale(6, RoundingMode.HALF_UP);
        }
        LocalDate effectiveDate = txnDate != null ? txnDate : LocalDate.now();
        return exchangeRateRepository
                .findFirstByCompanyIdAndFromCurrencyAndToCurrencyAndRateDateLessThanEqualOrderByRateDateDesc(
                        companyId, currency, baseCurrency, effectiveDate)
                .map(ExchangeRate::getRate)
                .map(r -> r.setScale(6, RoundingMode.HALF_UP))
                .orElseThrow(() -> new BusinessException("EXCHANGE_RATE_NOT_FOUND",
                        "No exchange rate configured for " + currency + " to " + baseCurrency + " on or before " + effectiveDate));
    }

    private static ZatcaInvoiceType resolveZatcaInvoiceType(ZatcaInvoiceType requested, Customer customer) {
        boolean hasTrn = customer != null && customer.getTrn() != null && !customer.getTrn().isBlank();
        if (requested == ZatcaInvoiceType.STANDARD && !hasTrn) {
            throw new BusinessException("ZATCA_TRN_REQUIRED",
                    "Standard (B2B) tax invoice requires the customer to have a TRN / Tax ID. Add a TRN on the customer or select Simplified (B2C).");
        }
        if (requested != null) {
            return requested;
        }
        return hasTrn ? ZatcaInvoiceType.STANDARD : ZatcaInvoiceType.SIMPLIFIED;
    }

    private InvoiceDto mapToDtoWithCustomer(Invoice invoice, Customer customer) {
        InvoiceDto dto = salesMapper.toInvoiceDto(invoice);
        String custName = customer != null ? customer.getName() : null;
        String custCode = customer != null ? customer.getCode() : null;
        List<InvoiceLineDto> lineDtos = salesMapper.toInvoiceLineDtoList(invoice.getLines());

        return new InvoiceDto(
                dto.id(),
                dto.companyId(),
                dto.invoiceNo(),
                dto.docType(),
                dto.customerId(),
                custName,
                custCode,
                dto.invoiceDate(),
                dto.dueDate(),
                dto.currencyCode(),
                dto.exchangeRate(),
                dto.subtotal(),
                dto.discountTotal(),
                dto.taxTotal(),
                dto.total(),
                dto.amountPaid(),
                dto.balanceDue(),
                dto.status(),
                dto.notes(),
                dto.quotationId(),
                dto.salespersonUserId(),
                dto.journalEntryId(),
                lineDtos,
                dto.zatcaUuid(),
                dto.zatcaStatus(),
                dto.zatcaError(),
                dto.zatcaQrCode(),
                dto.zatcaInvoiceType(),
                dto.originalInvoiceId(),
                dto.originalInvoiceNo(),
                dto.returnReason(),
                dto.restockInventory()
        );
    }
}

