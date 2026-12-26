package com.backend.finledger.crm.service.impl;

import com.backend.finledger.attachment.service.FileStorageService;
import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.DocType;
import com.backend.finledger.common.NumberSeriesService;
import com.backend.finledger.common.PageResponse;
import com.backend.finledger.common.pdf.FinLedgerPdfTheme;
import com.backend.finledger.common.pdf.PdfBillingHelper;
import com.backend.finledger.common.pdf.PdfBrandingHeaderBuilder;
import com.backend.finledger.common.pdf.PdfCellRenderers;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.crm.dto.*;
import com.backend.finledger.crm.entity.Lead;
import com.backend.finledger.crm.entity.Opportunity;
import com.backend.finledger.crm.entity.Quotation;
import com.backend.finledger.crm.entity.QuotationLine;
import com.backend.finledger.crm.entity.QuotationStatus;
import com.backend.finledger.crm.repository.LeadRepository;
import com.backend.finledger.crm.repository.OpportunityRepository;
import com.backend.finledger.crm.repository.QuotationLineRepository;
import com.backend.finledger.crm.repository.QuotationRepository;
import com.backend.finledger.crm.service.QuotationService;
import com.backend.finledger.inventory.entity.Item;
import com.backend.finledger.inventory.entity.ItemType;
import com.backend.finledger.inventory.entity.StockBalance;
import com.backend.finledger.inventory.entity.Warehouse;
import com.backend.finledger.inventory.repository.ItemRepository;
import com.backend.finledger.inventory.repository.StockBalanceRepository;
import com.backend.finledger.inventory.repository.WarehouseRepository;
import com.backend.finledger.ledger.entity.Account;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.sales.dto.InvoiceDto;
import com.backend.finledger.sales.dto.InvoiceLineRequest;
import com.backend.finledger.sales.entity.DeliveryNote;
import com.backend.finledger.sales.entity.DeliveryNoteStatus;
import com.backend.finledger.sales.repository.DeliveryNoteRepository;
import org.springframework.beans.factory.annotation.Autowired;
import com.backend.finledger.sales.dto.InvoiceRequest;
import com.backend.finledger.sales.entity.Customer;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceDocType;
import com.backend.finledger.sales.repository.CustomerRepository;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.sales.service.InvoiceService;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.tax.entity.TaxRate;
import com.backend.finledger.tax.repository.TaxRateRepository;
import com.backend.finledger.tax.service.TaxCalculator;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.PageSize;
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
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import com.backend.finledger.common.mail.MailService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
@Transactional
public class QuotationServiceImpl implements QuotationService {

    private static final Logger log = LoggerFactory.getLogger(QuotationServiceImpl.class);

    private final QuotationRepository quotationRepository;
    private final QuotationLineRepository quotationLineRepository;
    private final OpportunityRepository opportunityRepository;
    private final CustomerRepository customerRepository;
    private final LeadRepository leadRepository;
    private final TaxRateRepository taxRateRepository;
    private final AccountRepository accountRepository;
    private final ItemRepository itemRepository;
    private final WarehouseRepository warehouseRepository;
    private final StockBalanceRepository stockBalanceRepository;
    private final CompanyRepository companyRepository;
    private final NumberSeriesService numberSeriesService;
    private final TaxCalculator taxCalculator;
    private final InvoiceService invoiceService;
    private final InvoiceRepository invoiceRepository;
    private final MailService mailService;
    private final FileStorageService fileStorageService;

    @Autowired(required = false)
    private DeliveryNoteRepository deliveryNoteRepository;

    public void setDeliveryNoteRepository(DeliveryNoteRepository deliveryNoteRepository) {
        this.deliveryNoteRepository = deliveryNoteRepository;
    }

    public QuotationServiceImpl(QuotationRepository quotationRepository,
                                QuotationLineRepository quotationLineRepository,
                                OpportunityRepository opportunityRepository,
                                CustomerRepository customerRepository,
                                LeadRepository leadRepository,
                                TaxRateRepository taxRateRepository,
                                AccountRepository accountRepository,
                                ItemRepository itemRepository,
                                WarehouseRepository warehouseRepository,
                                StockBalanceRepository stockBalanceRepository,
                                CompanyRepository companyRepository,
                                NumberSeriesService numberSeriesService,
                                TaxCalculator taxCalculator,
                                InvoiceService invoiceService,
                                InvoiceRepository invoiceRepository,
                                MailService mailService) {
        this(quotationRepository, quotationLineRepository, opportunityRepository,
                customerRepository, leadRepository, taxRateRepository, accountRepository,
                itemRepository, warehouseRepository, stockBalanceRepository, companyRepository,
                numberSeriesService, taxCalculator, invoiceService, invoiceRepository, mailService, null);
    }

    @Autowired
    public QuotationServiceImpl(QuotationRepository quotationRepository,
                                QuotationLineRepository quotationLineRepository,
                                OpportunityRepository opportunityRepository,
                                CustomerRepository customerRepository,
                                LeadRepository leadRepository,
                                TaxRateRepository taxRateRepository,
                                AccountRepository accountRepository,
                                ItemRepository itemRepository,
                                WarehouseRepository warehouseRepository,
                                StockBalanceRepository stockBalanceRepository,
                                CompanyRepository companyRepository,
                                NumberSeriesService numberSeriesService,
                                TaxCalculator taxCalculator,
                                InvoiceService invoiceService,
                                InvoiceRepository invoiceRepository,
                                MailService mailService,
                                FileStorageService fileStorageService) {
        this.quotationRepository = quotationRepository;
        this.quotationLineRepository = quotationLineRepository;
        this.opportunityRepository = opportunityRepository;
        this.customerRepository = customerRepository;
        this.leadRepository = leadRepository;
        this.taxRateRepository = taxRateRepository;
        this.accountRepository = accountRepository;
        this.itemRepository = itemRepository;
        this.warehouseRepository = warehouseRepository;
        this.stockBalanceRepository = stockBalanceRepository;
        this.companyRepository = companyRepository;
        this.numberSeriesService = numberSeriesService;
        this.taxCalculator = taxCalculator;
        this.invoiceService = invoiceService;
        this.invoiceRepository = invoiceRepository;
        this.mailService = mailService;
        this.fileStorageService = fileStorageService;
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('QUOTATION_VIEW') or hasAuthority('CRM_VIEW_ALL')")
    public PageResponse<QuotationDto> getQuotations(Long customerId, Long opportunityId, QuotationStatus status,
                                                    LocalDate fromDate, LocalDate toDate, String search, Pageable pageable) {
        Long companyId = CurrentUser.getCompanyId();
        Page<Quotation> page = quotationRepository.searchQuotations(companyId, customerId, opportunityId, status, fromDate, toDate, search, pageable);
        return PageResponse.from(page.map(this::mapToDto));
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('QUOTATION_VIEW') or hasAuthority('CRM_VIEW_ALL')")
    public QuotationDto getQuotationById(Long id) {
        Long companyId = CurrentUser.getCompanyId();
        Quotation quotation = quotationRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("QUOTATION_NOT_FOUND", "Quotation not found with id: " + id));
        return mapToDto(quotation);
    }

    @Override
    @PreAuthorize("hasAuthority('QUOTATION_CREATE')")
    public QuotationDto createQuotation(QuotationRequest request) {
        Long companyId = CurrentUser.getCompanyId();
        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new BusinessException("COMPANY_NOT_FOUND", "Company not found"));

        validateTenantReferences(companyId, request);

        Quotation quotation = new Quotation();
        quotation.setCompanyId(companyId);
        String quotationNo = numberSeriesService.generateNextNumber(companyId, DocType.QUOTATION);
        quotation.setQuotationNo(quotationNo);

        quotation.setOpportunityId(request.opportunityId());
        quotation.setCustomerId(request.customerId());
        quotation.setLeadId(request.leadId());
        quotation.setQuoteDate(request.quoteDate());
        quotation.setValidUntil(request.validUntil());
        quotation.setCurrencyCode(request.currencyCode() != null ? request.currencyCode() : company.getBaseCurrency());
        quotation.setStatus(QuotationStatus.DRAFT);

        populateAndCalculateLines(quotation, request.lines(), companyId);

        Quotation saved = quotationRepository.save(quotation);
        return mapToDto(saved);
    }

    @Override
    @PreAuthorize("hasAuthority('QUOTATION_CREATE')")
    public QuotationDto updateQuotation(Long id, QuotationRequest request) {
        Long companyId = CurrentUser.getCompanyId();
        Quotation quotation = quotationRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("QUOTATION_NOT_FOUND", "Quotation not found with id: " + id));

        if (quotation.getStatus() != QuotationStatus.DRAFT && quotation.getStatus() != QuotationStatus.SENT) {
            throw new BusinessException("QUOTATION_NOT_EDITABLE", "Cannot edit quotation with status: " + quotation.getStatus());
        }

        validateTenantReferences(companyId, request);

        quotation.setOpportunityId(request.opportunityId());
        quotation.setCustomerId(request.customerId());
        quotation.setLeadId(request.leadId());
        quotation.setQuoteDate(request.quoteDate());
        quotation.setValidUntil(request.validUntil());
        if (request.currencyCode() != null) {
            quotation.setCurrencyCode(request.currencyCode());
        }

        populateAndCalculateLines(quotation, request.lines(), companyId);

        Quotation saved = quotationRepository.save(quotation);
        return mapToDto(saved);
    }

    @Override
    @PreAuthorize("hasAuthority('QUOTATION_SEND') or hasAuthority('QUOTATION_CREATE')")
    public QuotationDto sendQuotation(Long id) {
        Long companyId = CurrentUser.getCompanyId();
        Quotation quotation = quotationRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("QUOTATION_NOT_FOUND", "Quotation not found with id: " + id));

        if (quotation.getStatus() == QuotationStatus.DRAFT) {
            quotation.setStatus(QuotationStatus.SENT);
            quotation = quotationRepository.save(quotation);
        }

        String recipientEmail = null;
        String recipientName = "Customer";
        if (quotation.getCustomerId() != null) {
            Customer cust = customerRepository.findByCompanyIdAndId(companyId, quotation.getCustomerId()).orElse(null);
            if (cust != null) {
                recipientEmail = cust.getEmail();
                recipientName = cust.getName();
            }
        } else if (quotation.getLeadId() != null) {
            Lead lead = leadRepository.findByCompanyIdAndId(companyId, quotation.getLeadId()).orElse(null);
            if (lead != null) {
                recipientEmail = lead.getEmail();
                recipientName = lead.getCompanyName() != null ? lead.getCompanyName() : lead.getContactName();
            }
        }

        if (recipientEmail != null && !recipientEmail.isBlank()) {
            try {
                Company company = companyRepository.findById(companyId).orElse(null);
                String companyName = company != null ? company.getLegalName() : "FinLedger";
                byte[] pdfBytes = generateQuotationPdf(quotation.getId());
                String filename = quotation.getQuotationNo() + ".pdf";
                String subject = "Quotation #" + quotation.getQuotationNo() + " from " + companyName;
                String bodyHtml = "<p>Dear " + recipientName + ",</p>" +
                        "<p>Please find attached quotation <b>#" + quotation.getQuotationNo() + "</b> for <b>" +
                        quotation.getTotal() + " " + quotation.getCurrencyCode() + "</b>.</p>" +
                        "<p>Valid until: " + quotation.getValidUntil() + "</p>" +
                        "<p>Thank you.<br/>" + companyName + "</p>";
                mailService.sendEmailWithAttachment(recipientEmail, subject, bodyHtml, filename, pdfBytes);
            } catch (Exception e) {
                log.warn("Failed to dispatch quotation email for {}: {}", quotation.getQuotationNo(), e.getMessage());
            }
        }

        return mapToDto(quotation);
    }

    @Override
    @PreAuthorize("hasAuthority('QUOTATION_SEND') or hasAuthority('QUOTATION_CREATE')")
    public QuotationDto acceptQuotation(Long id) {
        Long companyId = CurrentUser.getCompanyId();
        Quotation quotation = quotationRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("QUOTATION_NOT_FOUND", "Quotation not found with id: " + id));

        if (quotation.getStatus() == QuotationStatus.INVOICED) {
            throw new BusinessException("QUOTATION_ALREADY_INVOICED", "Quotation is already converted to an invoice");
        }

        if (quotation.getStatus() != QuotationStatus.ACCEPTED) {
            quotation.setStatus(QuotationStatus.ACCEPTED);

            // Reserve inventory stock for lines with INVENTORY items
            Warehouse warehouse = warehouseRepository.findFirstByCompanyIdAndIsDefaultTrue(companyId)
                    .orElseGet(() -> warehouseRepository.findByCompanyId(companyId).stream().findFirst().orElse(null));

            boolean allowNegativeStock = companyRepository.findById(companyId)
                    .map(c -> Boolean.TRUE.equals(c.getAllowNegativeStock()))
                    .orElse(false);

            if (warehouse != null) {
                for (QuotationLine line : quotation.getLines()) {
                    if (line.getItemId() != null) {
                        Item item = itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).orElse(null);
                        if (item != null && item.getItemType() == ItemType.INVENTORY) {
                            StockBalance balance = stockBalanceRepository.findByItemIdAndWarehouseIdWithLock(item.getId(), warehouse.getId())
                                    .orElseGet(() -> new StockBalance(item.getId(), warehouse.getId()));
                            BigDecimal onHand = balance.getQtyOnHand() != null ? balance.getQtyOnHand() : BigDecimal.ZERO;
                            BigDecimal currentReserved = balance.getQtyReserved() != null ? balance.getQtyReserved() : BigDecimal.ZERO;
                            BigDecimal available = onHand.subtract(currentReserved);
                            if (!allowNegativeStock && available.compareTo(line.getQuantity()) < 0) {
                                throw new BusinessException("INSUFFICIENT_STOCK",
                                        "Insufficient unreserved stock for item " + item.getSku()
                                        + ". Available: " + available + ", requested: " + line.getQuantity());
                            }
                            balance.setQtyReserved(currentReserved.add(line.getQuantity()));
                            stockBalanceRepository.save(balance);
                        }
                    }
                }
            }

            quotation = quotationRepository.save(quotation);
        }

        return mapToDto(quotation);
    }

    @Override
    @PreAuthorize("hasAuthority('QUOTATION_SEND') or hasAuthority('QUOTATION_CREATE')")
    public QuotationDto rejectQuotation(Long id) {
        Long companyId = CurrentUser.getCompanyId();
        Quotation quotation = quotationRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("QUOTATION_NOT_FOUND", "Quotation not found with id: " + id));

        if (quotation.getStatus() == QuotationStatus.INVOICED) {
            throw new BusinessException("QUOTATION_ALREADY_INVOICED", "Cannot reject a quotation that has already been invoiced");
        }

        if (quotation.getStatus() == QuotationStatus.ACCEPTED) {
            Warehouse warehouse = warehouseRepository.findFirstByCompanyIdAndIsDefaultTrue(companyId)
                    .orElseGet(() -> warehouseRepository.findByCompanyId(companyId).stream().findFirst().orElse(null));
            if (warehouse != null) {
                for (QuotationLine line : quotation.getLines()) {
                    if (line.getItemId() != null) {
                        Item item = itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).orElse(null);
                        if (item != null && item.getItemType() == ItemType.INVENTORY) {
                            stockBalanceRepository.findByItemIdAndWarehouseIdWithLock(item.getId(), warehouse.getId())
                                    .ifPresent(balance -> {
                                        BigDecimal currentReserved = balance.getQtyReserved() != null
                                                ? balance.getQtyReserved() : BigDecimal.ZERO;
                                        BigDecimal qtyToRelease = line.getQuantity() != null
                                                ? line.getQuantity() : BigDecimal.ZERO;
                                        BigDecimal updated = currentReserved.subtract(qtyToRelease);
                                        balance.setQtyReserved(updated.compareTo(BigDecimal.ZERO) > 0 ? updated : BigDecimal.ZERO);
                                        stockBalanceRepository.save(balance);
                                    });
                        }
                    }
                }
            }
        }

        quotation.setStatus(QuotationStatus.REJECTED);
        quotation = quotationRepository.save(quotation);
        return mapToDto(quotation);
    }

    @Override
    @PreAuthorize("hasAuthority('QUOTATION_CONVERT')")
    public ConvertToInvoiceResponse convertToInvoice(Long id) {
        return convertToInvoice(id, null, null, null);
    }

    @Override
    @PreAuthorize("hasAuthority('QUOTATION_CONVERT')")
    public ConvertToInvoiceResponse convertToInvoice(Long id, LocalDate invoiceDate) {
        return convertToInvoice(id, invoiceDate, null, null);
    }

    @Override
    @PreAuthorize("hasAuthority('QUOTATION_CONVERT')")
    public ConvertToInvoiceResponse convertToInvoice(Long id, LocalDate invoiceDate, LocalDate dueDate, String notes) {
        Long companyId = CurrentUser.getCompanyId();
        Quotation quotation = quotationRepository.findByCompanyIdAndIdForUpdate(companyId, id)
                .orElseThrow(() -> new BusinessException("QUOTATION_NOT_FOUND", "Quotation not found with id: " + id));

        if (quotation.getInvoiceId() != null) {
            Invoice existingInvoice = invoiceRepository.findByCompanyIdAndId(companyId, quotation.getInvoiceId()).orElse(null);
            return new ConvertToInvoiceResponse(
                    quotation.getId(),
                    quotation.getQuotationNo(),
                    quotation.getInvoiceId(),
                    existingInvoice != null ? existingInvoice.getInvoiceNo() : null,
                    quotation.getStatus()
            );
        }

        if (quotation.getCustomerId() == null) {
            throw new BusinessException("CUSTOMER_REQUIRED_FOR_INVOICE", "Quotation must be linked to a customer before converting to an invoice");
        }

        if (deliveryNoteRepository != null) {
            DeliveryNote activeDn = deliveryNoteRepository.findByCompanyIdAndQuotationId(companyId, id).stream()
                    .filter(d -> d.getStatus() != DeliveryNoteStatus.VOID)
                    .findFirst()
                    .orElse(null);
            if (activeDn != null) {
                throw new BusinessException("DELIVERY_NOTE_EXISTS",
                        "Delivery Note " + activeDn.getDeliveryNo() + " (" + activeDn.getStatus()
                        + ") already exists for this quotation. Please convert to invoice from the Delivery Note, or void it first.");
            }
        }

        Warehouse warehouse = warehouseRepository.findFirstByCompanyIdAndIsDefaultTrue(companyId)
                .orElseGet(() -> warehouseRepository.findByCompanyId(companyId).stream().findFirst().orElse(null));

        Account defaultIncomeAccount = accountRepository.findByCompanyIdAndCode(companyId, "4100")
                .orElseGet(() -> accountRepository.findByCompanyIdOrderByCodeAsc(companyId).stream()
                        .filter(a -> "INCOME".equalsIgnoreCase(a.getAccountType().name()))
                        .findFirst()
                        .orElseThrow(() -> new BusinessException("INCOME_ACCOUNT_NOT_FOUND", "No income revenue account configured for invoice lines")));

        List<InvoiceLineRequest> invoiceLines = new ArrayList<>();
        for (QuotationLine ql : quotation.getLines()) {
            Long accountId = defaultIncomeAccount.getId();
            if (ql.getItemId() != null) {
                Item item = itemRepository.findByCompanyIdAndId(companyId, ql.getItemId()).orElse(null);
                if (item != null && item.getIncomeAccountId() != null) {
                    accountId = item.getIncomeAccountId();
                }
            }

            invoiceLines.add(new InvoiceLineRequest(
                    ql.getLineNo(),
                    ql.getItemId(),
                    ql.getDescription(),
                    ql.getQuantity(),
                    ql.getUnitPrice(),
                    ql.getDiscountPct(),
                    ql.getTaxRateId(),
                    accountId,
                    warehouse != null ? warehouse.getId() : null,
                    null
            ));
        }

        LocalDate effectiveInvoiceDate = invoiceDate != null ? invoiceDate : LocalDate.now();
        String effectiveNotes = (notes != null && !notes.isBlank())
                ? notes.trim()
                : "Converted from Quotation " + quotation.getQuotationNo();
        InvoiceRequest invoiceRequest = new InvoiceRequest(
                InvoiceDocType.INVOICE,
                quotation.getCustomerId(),
                effectiveInvoiceDate,
                dueDate,
                quotation.getCurrencyCode(),
                null,
                effectiveNotes,
                quotation.getId(),
                null,
                invoiceLines
        );

        InvoiceDto invoiceDto = invoiceService.createInvoice(invoiceRequest);

        quotation.setStatus(QuotationStatus.INVOICED);
        quotation.setInvoiceId(invoiceDto.id());
        quotationRepository.save(quotation);

        return new ConvertToInvoiceResponse(
                quotation.getId(),
                quotation.getQuotationNo(),
                invoiceDto.id(),
                invoiceDto.invoiceNo(),
                quotation.getStatus()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] generateQuotationPdf(Long id) {
        Long companyId = CurrentUser.getCompanyId();
        Quotation quotation = quotationRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("QUOTATION_NOT_FOUND", "Quotation not found with id: " + id));

        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new BusinessException("COMPANY_NOT_FOUND", "Company not found"));

        String customerName = "N/A";
        String customerTrn = null;
        String customerEmail = null;
        String customerAddress = null;
        String customerPhone = null;
        if (quotation.getCustomerId() != null) {
            Customer cust = customerRepository.findByCompanyIdAndId(companyId, quotation.getCustomerId()).orElse(null);
            if (cust != null) {
                customerName = cust.getName() + (cust.getCode() != null ? " (" + cust.getCode() + ")" : "");
                customerTrn = cust.getTrn();
                customerEmail = cust.getEmail();
                customerAddress = cust.getBillingAddress();
                customerPhone = cust.getPhone();
            }
        } else if (quotation.getLeadId() != null) {
            Lead lead = leadRepository.findByCompanyIdAndId(companyId, quotation.getLeadId()).orElse(null);
            if (lead != null) {
                customerName = lead.getCompanyName() != null ? lead.getCompanyName() : lead.getContactName();
                customerEmail = lead.getEmail();
                customerPhone = lead.getPhone();
            }
        }

        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            Document document = new Document(PageSize.A4, 36, 36, 36, 46);
            PdfWriter writer = PdfWriter.getInstance(document, baos);
            writer.setPageEvent(new PdfCellRenderers.FinLedgerPageFooterEvent(
                    company.getLegalName(), "PRICE QUOTATION #" + quotation.getQuotationNo()));
            document.open();

            PdfBrandingHeaderBuilder.addCenteredLogoHeader(
                    document,
                    company,
                    fileStorageService
            );

            PdfBillingHelper.addBilingualTitleBanner(document, "PRICE QUOTATION", quotation.getQuotationNo(), "عرض سعر");

            List<PdfBillingHelper.BilingualMetaRow> quotedToRows = new ArrayList<>();
            quotedToRows.add(new PdfBillingHelper.BilingualMetaRow("Customer", "العميل", customerName));
            if (customerTrn != null && !customerTrn.isBlank()) {
                quotedToRows.add(new PdfBillingHelper.BilingualMetaRow("VAT Number", "الرقم الضريبي", customerTrn));
            }
            if (customerAddress != null && !customerAddress.isBlank()) {
                quotedToRows.add(new PdfBillingHelper.BilingualMetaRow("Address", "العنوان", customerAddress));
            }
            if (customerEmail != null && !customerEmail.isBlank()) {
                quotedToRows.add(new PdfBillingHelper.BilingualMetaRow("Email", "البريد الإلكتروني", customerEmail));
            }
            if (customerPhone != null && !customerPhone.isBlank()) {
                quotedToRows.add(new PdfBillingHelper.BilingualMetaRow("Phone", "الهاتف", customerPhone));
            }

            List<PdfBillingHelper.BilingualMetaRow> metaRows = List.of(
                    new PdfBillingHelper.BilingualMetaRow("Quote Date", "تاريخ العرض", FinLedgerPdfTheme.fmtDate(quotation.getQuoteDate())),
                    new PdfBillingHelper.BilingualMetaRow("Valid Until", "صالح حتى", FinLedgerPdfTheme.fmtDate(quotation.getValidUntil())),
                    new PdfBillingHelper.BilingualMetaRow("Currency", "العملة", quotation.getCurrencyCode()),
                    new PdfBillingHelper.BilingualMetaRow("Status", "الحالة", quotation.getStatus().name())
            );
            PdfBillingHelper.addBilingualTwoColumnMetaCards(
                    document, "QUOTED TO", "عرض سعر إلى", quotedToRows, "QUOTATION DETAILS", "تفاصيل عرض السعر", metaRows);

            PdfPTable table = new PdfPTable(9);
            table.setWidthPercentage(100);
            table.setWidths(new float[]{4f, 20f, 17f, 7f, 10f, 7f, 8f, 11f, 16f});
            table.setHeaderRows(1);

            PdfBillingHelper.addZatcaLineTableHeaders(
                    table,
                    new String[]{"#", "ITEM", "DESCRIPTION", "QTY", "UNIT PRICE", "DISC %", "VAT %", "VAT", "TOTAL (" + quotation.getCurrencyCode() + ")"},
                    new String[]{"", "الصنف", "الوصف", "الكمية", "سعر الوحدة", "الخصم", "نسبة الضريبة", "قيمة الضريبة", "المجموع بدون ضريبة"},
                    new int[]{Element.ALIGN_CENTER, Element.ALIGN_LEFT, Element.ALIGN_LEFT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT}
            );

            java.util.Map<Long, BigDecimal> taxRateCache = new java.util.HashMap<>();
            java.util.Set<BigDecimal> distinctPositiveRates = new java.util.LinkedHashSet<>();
            int rowIdx = 0;
            for (QuotationLine line : quotation.getLines()) {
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

                TaxCalculator.CalculatedLine calc = taxCalculator.calculateLine(
                        line.getQuantity(),
                        line.getUnitPrice(),
                        line.getDiscountPct(),
                        vatRatePct
                );
                BigDecimal lineTax = calc.taxAmount();
                BigDecimal lineExclVat = calc.netAmount();
                table.addCell(PdfBillingHelper.zatcaGridBodyCell(FinLedgerPdfTheme.fmtMoney(lineTax), FinLedgerPdfTheme.FONT_BODY, Element.ALIGN_RIGHT, shaded));
                table.addCell(PdfBillingHelper.zatcaGridBodyCell(FinLedgerPdfTheme.fmtMoney(lineExclVat), FinLedgerPdfTheme.FONT_BODY_BOLD, Element.ALIGN_RIGHT, shaded));
            }
            document.add(table);

            String ccy = quotation.getCurrencyCode();
            BigDecimal grossSubtotal = quotation.getSubtotal() != null ? quotation.getSubtotal() : BigDecimal.ZERO;
            BigDecimal taxTotal = quotation.getTaxTotal() != null ? quotation.getTaxTotal() : BigDecimal.ZERO;
            BigDecimal grandTotal = quotation.getTotal() != null ? quotation.getTotal() : BigDecimal.ZERO;
            BigDecimal discountTotal = grossSubtotal.add(taxTotal).subtract(grandTotal);
            BigDecimal netSubtotal = grandTotal.subtract(taxTotal);

            String vatSummaryEn = distinctPositiveRates.size() == 1
                    ? "VAT (" + FinLedgerPdfTheme.fmtQty(distinctPositiveRates.iterator().next()) + "%)"
                    : "VAT Amount";
            List<PdfBillingHelper.BilingualTotalsRow> totalRows = new ArrayList<>();
            totalRows.add(new PdfBillingHelper.BilingualTotalsRow("Subtotal (Excl. VAT)", "المجموع الفرعي بدون ضريبة", FinLedgerPdfTheme.fmtMoney(netSubtotal) + " " + ccy, false, false));
            if (discountTotal.compareTo(new BigDecimal("0.005")) > 0) {
                totalRows.add(new PdfBillingHelper.BilingualTotalsRow("Discount", "الخصم", "-" + FinLedgerPdfTheme.fmtMoney(discountTotal) + " " + ccy, false, false));
            }
            totalRows.add(new PdfBillingHelper.BilingualTotalsRow(vatSummaryEn, "قيمة الضريبة", FinLedgerPdfTheme.fmtMoney(taxTotal) + " " + ccy, false, false));
            totalRows.add(new PdfBillingHelper.BilingualTotalsRow("Grand Total (Incl. VAT)", "المجموع شامل الضريبة", FinLedgerPdfTheme.fmtMoney(grandTotal) + " " + ccy, true, true));
            PdfBillingHelper.addBilingualTotalsCard(document, totalRows);

            PdfBillingHelper.addBilingualNotesBox(
                    document,
                    "AMOUNT IN WORDS",
                    "المبلغ كتابةً",
                    com.backend.finledger.common.pdf.AmountInWords.toWords(grandTotal, ccy),
                    com.backend.finledger.common.pdf.AmountInWords.toArabicWords(grandTotal, ccy),
                    true
            );

            document.close();
            return baos.toByteArray();
        } catch (Exception e) {
            throw new BusinessException("PDF_GENERATION_FAILED", "Failed to generate quotation PDF: " + e.getMessage());
        }
    }

    private void validateTenantReferences(Long companyId, QuotationRequest request) {
        if (request.customerId() != null) {
            customerRepository.findByCompanyIdAndId(companyId, request.customerId())
                    .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND",
                            "Customer not found for id: " + request.customerId()));
        }
        if (request.opportunityId() != null) {
            opportunityRepository.findByCompanyIdAndId(companyId, request.opportunityId())
                    .orElseThrow(() -> new BusinessException("OPPORTUNITY_NOT_FOUND",
                            "Opportunity not found for id: " + request.opportunityId()));
        }
        if (request.leadId() != null) {
            leadRepository.findByCompanyIdAndId(companyId, request.leadId())
                    .orElseThrow(() -> new BusinessException("LEAD_NOT_FOUND",
                            "Lead not found for id: " + request.leadId()));
        }
    }

    private void populateAndCalculateLines(Quotation quotation, List<QuotationLineRequest> lineRequests, Long companyId) {
        quotation.getLines().clear();
        short lineNo = 1;
        List<TaxCalculator.CalculatedLine> calculatedLines = new ArrayList<>();

        for (QuotationLineRequest lr : lineRequests) {
            if (lr.itemId() != null) {
                itemRepository.findByCompanyIdAndId(companyId, lr.itemId())
                        .orElseThrow(() -> new BusinessException("ITEM_NOT_FOUND",
                                "Item not found for id: " + lr.itemId()));
            }
            BigDecimal taxRateValue = BigDecimal.ZERO;
            if (lr.taxRateId() != null) {
                TaxRate taxRate = taxRateRepository.findByCompanyIdAndId(companyId, lr.taxRateId())
                        .orElseThrow(() -> new BusinessException("TAX_RATE_NOT_FOUND", "Tax rate not found for id: " + lr.taxRateId()));
                taxRateValue = taxRate.getRate();
            }

            TaxCalculator.CalculatedLine calc = taxCalculator.calculateLine(
                    lr.quantity(),
                    lr.unitPrice(),
                    lr.discountPct(),
                    taxRateValue
            );
            calculatedLines.add(calc);

            QuotationLine line = new QuotationLine();
            line.setLineNo(lineNo++);
            line.setItemId(lr.itemId());
            line.setDescription(lr.description());
            line.setQuantity(lr.quantity());
            line.setUnitPrice(lr.unitPrice());
            line.setDiscountPct(lr.discountPct() != null ? lr.discountPct() : BigDecimal.ZERO);
            line.setTaxRateId(lr.taxRateId());
            line.setLineTotal(calc.lineTotal());

            quotation.addLine(line);
        }

        TaxCalculator.CalculatedDocumentTotals totals = taxCalculator.calculateDocumentTotals(calculatedLines);
        quotation.setSubtotal(totals.subtotal());
        quotation.setTaxTotal(totals.taxTotal());
        quotation.setTotal(totals.grandTotal());
    }

    private QuotationDto mapToDto(Quotation quotation) {
        Long companyId = quotation.getCompanyId();
        String oppTitle = null;
        if (quotation.getOpportunityId() != null) {
            oppTitle = opportunityRepository.findByCompanyIdAndId(companyId, quotation.getOpportunityId())
                    .map(Opportunity::getTitle)
                    .orElse(null);
        }

        String customerName = null;
        if (quotation.getCustomerId() != null) {
            customerName = customerRepository.findByCompanyIdAndId(companyId, quotation.getCustomerId())
                    .map(Customer::getName)
                    .orElse(null);
        }

        String leadNo = null;
        if (quotation.getLeadId() != null) {
            leadNo = leadRepository.findByCompanyIdAndId(companyId, quotation.getLeadId())
                    .map(Lead::getLeadNo)
                    .orElse(null);
        }

        String invoiceNo = null;
        if (quotation.getInvoiceId() != null) {
            invoiceNo = invoiceRepository.findByCompanyIdAndId(companyId, quotation.getInvoiceId())
                    .map(Invoice::getInvoiceNo)
                    .orElse(null);
        }

        List<QuotationLineDto> lines = quotation.getLines().stream()
                .map(l -> {
                    String itemSku = null;
                    String itemName = null;
                    if (l.getItemId() != null) {
                        Item item = itemRepository.findByCompanyIdAndId(companyId, l.getItemId()).orElse(null);
                        if (item != null) {
                            itemSku = item.getSku();
                            itemName = item.getName();
                        }
                    }
                    BigDecimal taxRatePct = null;
                    if (l.getTaxRateId() != null) {
                        taxRatePct = taxRateRepository.findByCompanyIdAndId(companyId, l.getTaxRateId())
                                .map(TaxRate::getRate)
                                .orElse(null);
                    }
                    return new QuotationLineDto(
                            l.getId(),
                            l.getLineNo(),
                            l.getItemId(),
                            itemSku,
                            itemName,
                            l.getDescription(),
                            l.getQuantity(),
                            l.getUnitPrice(),
                            l.getDiscountPct(),
                            l.getTaxRateId(),
                            taxRatePct,
                            l.getLineTotal()
                    );
                })
                .toList();

        return new QuotationDto(
                quotation.getId(),
                quotation.getCompanyId(),
                quotation.getQuotationNo(),
                quotation.getOpportunityId(),
                oppTitle,
                quotation.getCustomerId(),
                customerName,
                quotation.getLeadId(),
                leadNo,
                quotation.getQuoteDate(),
                quotation.getValidUntil(),
                quotation.getCurrencyCode(),
                quotation.getSubtotal(),
                quotation.getTaxTotal(),
                quotation.getTotal(),
                quotation.getStatus(),
                quotation.getInvoiceId(),
                invoiceNo,
                lines,
                quotation.getCreatedAt()
        );
    }

}
