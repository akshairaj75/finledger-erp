package com.backend.finledger.purchases.service.impl;

import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.DocType;
import com.backend.finledger.common.NumberSeriesService;
import com.backend.finledger.common.PageResponse;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.currency.entity.ExchangeRate;
import com.backend.finledger.currency.repository.ExchangeRateRepository;
import com.backend.finledger.inventory.entity.Item;
import com.backend.finledger.inventory.entity.ItemType;
import com.backend.finledger.inventory.entity.MovementType;
import com.backend.finledger.inventory.entity.StockSourceType;
import com.backend.finledger.inventory.entity.Warehouse;
import com.backend.finledger.inventory.repository.ItemRepository;
import com.backend.finledger.inventory.repository.WarehouseRepository;
import com.backend.finledger.inventory.service.StockService;
import com.backend.finledger.ledger.dto.JournalEntryDto;
import com.backend.finledger.ledger.dto.JournalLineRequest;
import com.backend.finledger.ledger.dto.SourceDocumentPostingRequest;
import com.backend.finledger.ledger.entity.Account;
import com.backend.finledger.ledger.entity.JournalSourceType;
import com.backend.finledger.ledger.entity.PartyType;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.ledger.service.PostingService;
import com.backend.finledger.banking.entity.BankAccount;
import com.backend.finledger.banking.repository.BankAccountRepository;
import com.backend.finledger.purchases.dto.ApplyDebitNoteRequest;
import com.backend.finledger.purchases.dto.BillDto;
import com.backend.finledger.purchases.dto.BillLineRequest;
import com.backend.finledger.purchases.dto.BillRequest;
import com.backend.finledger.purchases.dto.DebitNoteApplicationDto;
import com.backend.finledger.purchases.dto.DebitNoteRefundDto;
import com.backend.finledger.purchases.dto.RefundDebitNoteRequest;
import com.backend.finledger.purchases.dto.ReturnableBillLineDto;
import com.backend.finledger.purchases.entity.Bill;
import com.backend.finledger.purchases.entity.BillDocType;
import com.backend.finledger.purchases.entity.BillLine;
import com.backend.finledger.purchases.entity.BillStatus;
import com.backend.finledger.purchases.entity.DebitNoteApplication;
import com.backend.finledger.purchases.entity.DebitNoteRefund;
import com.backend.finledger.purchases.entity.Vendor;
import com.backend.finledger.purchases.mapper.PurchasesMapper;
import com.backend.finledger.purchases.repository.BillRepository;
import com.backend.finledger.purchases.repository.DebitNoteApplicationRepository;
import com.backend.finledger.purchases.repository.DebitNoteRefundRepository;
import com.backend.finledger.purchases.repository.VendorRepository;
import com.backend.finledger.purchases.service.BillService;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.tax.entity.TaxRate;
import com.backend.finledger.tax.repository.TaxRateRepository;
import com.backend.finledger.tax.service.TaxCalculator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class BillServiceImpl implements BillService {

    private final BillRepository billRepository;
    private final VendorRepository vendorRepository;
    private final TaxRateRepository taxRateRepository;
    private final AccountRepository accountRepository;
    private final CompanyRepository companyRepository;
    private final PostingService postingService;
    private final NumberSeriesService numberSeriesService;
    private final TaxCalculator taxCalculator;
    private final PurchasesMapper purchasesMapper;
    private final ItemRepository itemRepository;
    private final WarehouseRepository warehouseRepository;
    private final StockService stockService;

    @Autowired(required = false)
    private ExchangeRateRepository exchangeRateRepository;

    @Autowired(required = false)
    private BankAccountRepository bankAccountRepository;

    @Autowired(required = false)
    private DebitNoteRefundRepository debitNoteRefundRepository;

    @Autowired(required = false)
    private DebitNoteApplicationRepository debitNoteApplicationRepository;

    public void setBankAccountRepository(BankAccountRepository bankAccountRepository) {
        this.bankAccountRepository = bankAccountRepository;
    }

    public void setDebitNoteRefundRepository(DebitNoteRefundRepository debitNoteRefundRepository) {
        this.debitNoteRefundRepository = debitNoteRefundRepository;
    }

    public void setDebitNoteApplicationRepository(DebitNoteApplicationRepository debitNoteApplicationRepository) {
        this.debitNoteApplicationRepository = debitNoteApplicationRepository;
    }

    public BillServiceImpl(BillRepository billRepository,
                           VendorRepository vendorRepository,
                           TaxRateRepository taxRateRepository,
                           AccountRepository accountRepository,
                           CompanyRepository companyRepository,
                           PostingService postingService,
                           NumberSeriesService numberSeriesService,
                           TaxCalculator taxCalculator,
                           PurchasesMapper purchasesMapper,
                           ItemRepository itemRepository,
                           WarehouseRepository warehouseRepository,
                           StockService stockService) {
        this.billRepository = billRepository;
        this.vendorRepository = vendorRepository;
        this.taxRateRepository = taxRateRepository;
        this.accountRepository = accountRepository;
        this.companyRepository = companyRepository;
        this.postingService = postingService;
        this.numberSeriesService = numberSeriesService;
        this.taxCalculator = taxCalculator;
        this.purchasesMapper = purchasesMapper;
        this.itemRepository = itemRepository;
        this.warehouseRepository = warehouseRepository;
        this.stockService = stockService;
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('BILL_CREATE')")
    public BillDto createBill(BillRequest request) {
        Long companyId = CurrentUser.getCompanyId();

        Vendor vendor = vendorRepository.findByCompanyIdAndId(companyId, request.vendorId())
                .orElseThrow(() -> new BusinessException("VENDOR_NOT_FOUND", "Vendor not found with id: " + request.vendorId()));

        if (request.vendorInvoiceNo() != null && !request.vendorInvoiceNo().trim().isEmpty()) {
            if (billRepository.existsByVendorIdAndVendorInvoiceNoAndStatusNot(
                    vendor.getId(), request.vendorInvoiceNo().trim(), BillStatus.VOID)) {
                throw new BusinessException("DUPLICATE_VENDOR_INVOICE_NO",
                        "Vendor invoice number '" + request.vendorInvoiceNo() + "' already exists for vendor " + vendor.getName());
            }
        }

        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new BusinessException("COMPANY_NOT_FOUND", "Company not found"));

        Bill bill = new Bill();
        bill.setCompanyId(companyId);
        bill.setBillNo("DRAFT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        bill.setVendorInvoiceNo(request.vendorInvoiceNo() != null ? request.vendorInvoiceNo().trim() : null);
        bill.setDocType(request.docType() != null ? request.docType() : BillDocType.BILL);
        bill.setVendorId(vendor.getId());
        bill.setBillDate(request.billDate());

        LocalDate dueDate = request.dueDate();
        if (dueDate == null) {
            short terms = vendor.getPaymentTermsDays() != null ? vendor.getPaymentTermsDays() : 30;
            dueDate = request.billDate().plusDays(terms);
        }
        bill.setDueDate(dueDate);

        String currency = request.currencyCode() != null ? request.currencyCode() : vendor.getCurrencyCode();
        if (currency == null) {
            currency = company.getBaseCurrency();
        }
        currency = currency.toUpperCase(java.util.Locale.ROOT);
        bill.setCurrencyCode(currency);

        BigDecimal exchangeRate = resolveExchangeRate(
                companyId, currency, company.getBaseCurrency(), request.billDate(), request.exchangeRate());
        bill.setExchangeRate(exchangeRate);
        bill.setStatus(BillStatus.DRAFT);
        bill.setNotes(request.notes());
        bill.setReturnReason(request.returnReason());
        bill.setReturnInventory(request.returnInventory() != null ? request.returnInventory() : Boolean.TRUE);

        if (bill.getDocType() == BillDocType.DEBIT_NOTE && request.originalBillId() != null) {
            validateAndBindOriginalBill(companyId, bill, request, null);
            vendor = vendorRepository.findByCompanyIdAndId(companyId, bill.getVendorId()).orElse(vendor);
        }

        populateAndCalculateLines(bill, request.lines(), companyId);

        Bill saved = billRepository.save(bill);
        return mapToDtoWithVendor(saved, vendor);
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('BILL_CREATE')")
    public BillDto updateBill(Long id, BillRequest request) {
        Long companyId = CurrentUser.getCompanyId();

        Bill bill = billRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("BILL_NOT_FOUND", "Bill not found with id: " + id));

        if (bill.getStatus() != BillStatus.DRAFT) {
            throw new BusinessException("BILL_NOT_EDITABLE", "Only draft bills can be edited. Current status: " + bill.getStatus());
        }

        Vendor vendor = vendorRepository.findByCompanyIdAndId(companyId, request.vendorId())
                .orElseThrow(() -> new BusinessException("VENDOR_NOT_FOUND", "Vendor not found with id: " + request.vendorId()));

        if (request.vendorInvoiceNo() != null && !request.vendorInvoiceNo().trim().isEmpty()) {
            if (billRepository.existsByVendorIdAndVendorInvoiceNoAndIdNotAndStatusNot(
                    vendor.getId(), request.vendorInvoiceNo().trim(), id, BillStatus.VOID)) {
                throw new BusinessException("DUPLICATE_VENDOR_INVOICE_NO",
                        "Vendor invoice number '" + request.vendorInvoiceNo() + "' already exists for vendor " + vendor.getName());
            }
        }

        bill.setDocType(request.docType() != null ? request.docType() : bill.getDocType());
        bill.setVendorInvoiceNo(request.vendorInvoiceNo() != null ? request.vendorInvoiceNo().trim() : null);
        bill.setVendorId(vendor.getId());
        bill.setBillDate(request.billDate());

        LocalDate dueDate = request.dueDate();
        if (dueDate == null) {
            short terms = vendor.getPaymentTermsDays() != null ? vendor.getPaymentTermsDays() : 30;
            dueDate = request.billDate().plusDays(terms);
        }
        bill.setDueDate(dueDate);

        if (request.currencyCode() != null) {
            bill.setCurrencyCode(request.currencyCode());
        }
        if (request.exchangeRate() != null && request.exchangeRate().compareTo(BigDecimal.ZERO) > 0) {
            bill.setExchangeRate(request.exchangeRate());
        }
        bill.setNotes(request.notes());
        if (request.returnReason() != null) {
            bill.setReturnReason(request.returnReason());
        }
        if (request.returnInventory() != null) {
            bill.setReturnInventory(request.returnInventory());
        }

        if (bill.getDocType() == BillDocType.DEBIT_NOTE && request.originalBillId() != null) {
            validateAndBindOriginalBill(companyId, bill, request, bill.getId());
            vendor = vendorRepository.findByCompanyIdAndId(companyId, bill.getVendorId()).orElse(vendor);
        }

        bill.clearLines();
        populateAndCalculateLines(bill, request.lines(), companyId);

        Bill saved = billRepository.save(bill);
        return mapToDtoWithVendor(saved, vendor);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('BILL_VIEW')")
    public BillDto getBillById(Long id) {
        Long companyId = CurrentUser.getCompanyId();
        Bill bill = billRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("BILL_NOT_FOUND", "Bill not found with id: " + id));

        Vendor vendor = vendorRepository.findByCompanyIdAndId(companyId, bill.getVendorId()).orElse(null);
        return mapToDtoWithVendor(bill, vendor);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('BILL_VIEW')")
    public PageResponse<BillDto> getBills(Long vendorId, Pageable pageable) {
        return getBills(vendorId, null, null, null, null, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('BILL_VIEW')")
    public PageResponse<BillDto> getBills(
            Long vendorId,
            BillStatus status,
            LocalDate from,
            LocalDate to,
            String q,
            Pageable pageable) {
        return getBills(vendorId, status, null, from, to, q, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('BILL_VIEW')")
    public PageResponse<BillDto> getBills(
            Long vendorId,
            BillStatus status,
            BillDocType docType,
            LocalDate from,
            LocalDate to,
            String q,
            Pageable pageable) {
        Long companyId = CurrentUser.getCompanyId();
        String searchTerm = (q != null && !q.isBlank()) ? q.trim() : null;
        Page<Bill> page = billRepository.searchBills(companyId, vendorId, status, docType, from, to, searchTerm, pageable);

        return PageResponse.from(page.map(b -> {
            Vendor vendor = vendorRepository.findByCompanyIdAndId(companyId, b.getVendorId()).orElse(null);
            return mapToDtoWithVendor(b, vendor);
        }));
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('BILL_APPROVE')")
    public BillDto approveBill(Long id) {
        Long companyId = CurrentUser.getCompanyId();

        Bill bill = billRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("BILL_NOT_FOUND", "Bill not found with id: " + id));

        if (bill.getStatus() != BillStatus.DRAFT) {
            throw new BusinessException("INVALID_STATUS", "Only draft bills can be approved. Current status: " + bill.getStatus());
        }

        Vendor vendor = vendorRepository.findByCompanyIdAndId(companyId, bill.getVendorId())
                .orElseThrow(() -> new BusinessException("VENDOR_NOT_FOUND", "Vendor not found for id: " + bill.getVendorId()));

        DocType numberSeriesDocType = (bill.getDocType() == BillDocType.DEBIT_NOTE) ? DocType.DEBIT_NOTE : DocType.BILL;
        String generatedNo = numberSeriesService.generateNextNumber(companyId, numberSeriesDocType);
        bill.setBillNo(generatedNo);
        bill.setStatus(BillStatus.APPROVED);

        List<JournalLineRequest> journalLines = new ArrayList<>();

        if (bill.getDocType() == BillDocType.BILL) {
            // Posting Rule:
            // Dr Expense/Inventory per line (net amount)
            // Dr Input VAT (tax amount)
            // Cr Accounts Payable (total)
            for (BillLine line : bill.getLines()) {
                BigDecimal netAmount = line.getLineTotal().subtract(line.getTaxAmount());
                if (netAmount.compareTo(BigDecimal.ZERO) > 0) {
                    journalLines.add(new JournalLineRequest(
                            line.getAccountId(),
                            line.getCostCenterId(),
                            line.getDescription(),
                            netAmount,
                            BigDecimal.ZERO,
                            null,
                            null
                    ));
                }

                if (line.getTaxAmount().compareTo(BigDecimal.ZERO) > 0 && line.getTaxRateId() != null) {
                    TaxRate taxRate = taxRateRepository.findByCompanyIdAndId(companyId, line.getTaxRateId())
                            .orElseThrow(() -> new BusinessException("TAX_RATE_NOT_FOUND", "Tax rate not found for id: " + line.getTaxRateId()));

                    Long purchaseTaxAccountId = taxRate.getPurchaseAccountId();
                    if (purchaseTaxAccountId == null) {
                        throw new BusinessException("TAX_ACCOUNT_MISSING", "Tax rate " + taxRate.getCode() + " is missing a purchase GL account");
                    }

                    journalLines.add(new JournalLineRequest(
                            purchaseTaxAccountId,
                            line.getCostCenterId(),
                            "Input VAT (" + taxRate.getCode() + ") - " + bill.getBillNo(),
                            line.getTaxAmount(),
                            BigDecimal.ZERO,
                            null,
                            null
                    ));
                }

                // If inventory item, receive stock into warehouse
                if (line.getItemId() != null) {
                    itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).ifPresent(item -> {
                        if (item.getItemType() == ItemType.INVENTORY) {
                            Long whId = resolveWarehouseId(companyId, line.getWarehouseId());

                            BigDecimal effectiveRate = (bill.getExchangeRate() != null && bill.getExchangeRate().compareTo(BigDecimal.ZERO) > 0)
                                    ? bill.getExchangeRate() : BigDecimal.ONE;
                            BigDecimal baseUnitCost = line.getUnitPrice().multiply(effectiveRate).setScale(4, RoundingMode.HALF_UP);

                            stockService.receiveStock(
                                    companyId,
                                    item.getId(),
                                    whId,
                                    line.getQuantity(),
                                    baseUnitCost,
                                    MovementType.PURCHASE,
                                    StockSourceType.BILL,
                                    bill.getId(),
                                    line.getId(),
                                    null,
                                    bill.getBillDate()
                            );
                        }
                    });
                }
            }

            journalLines.add(new JournalLineRequest(
                    vendor.getApAccountId(),
                    null,
                    "AP - Bill #" + bill.getBillNo() + (bill.getVendorInvoiceNo() != null ? " (" + bill.getVendorInvoiceNo() + ")" : ""),
                    BigDecimal.ZERO,
                    bill.getTotal(),
                    PartyType.VENDOR,
                    vendor.getId()
            ));
        } else {
            // DEBIT NOTE
            if (bill.getOriginalBillId() != null) {
                validateReturnQuantitiesForPosting(companyId, bill);
            }

            // Dr Accounts Payable (total)
            // Cr Expense/Inventory per line (net amount)
            // Cr Input VAT (tax amount)
            journalLines.add(new JournalLineRequest(
                    vendor.getApAccountId(),
                    null,
                    "AP Debit Note #" + bill.getBillNo(),
                    bill.getTotal(),
                    BigDecimal.ZERO,
                    PartyType.VENDOR,
                    vendor.getId()
            ));

            for (BillLine line : bill.getLines()) {
                BigDecimal netAmount = line.getLineTotal().subtract(line.getTaxAmount());
                if (netAmount.compareTo(BigDecimal.ZERO) > 0) {
                    journalLines.add(new JournalLineRequest(
                            line.getAccountId(),
                            line.getCostCenterId(),
                            "Debit Note: " + line.getDescription(),
                            BigDecimal.ZERO,
                            netAmount,
                            null,
                            null
                    ));
                }

                if (line.getTaxAmount().compareTo(BigDecimal.ZERO) > 0 && line.getTaxRateId() != null) {
                    TaxRate taxRate = taxRateRepository.findByCompanyIdAndId(companyId, line.getTaxRateId())
                            .orElseThrow(() -> new BusinessException("TAX_RATE_NOT_FOUND", "Tax rate not found for id: " + line.getTaxRateId()));

                    Long purchaseTaxAccountId = taxRate.getPurchaseAccountId();
                    if (purchaseTaxAccountId == null) {
                        throw new BusinessException("TAX_ACCOUNT_MISSING", "Tax rate " + taxRate.getCode() + " is missing a purchase GL account");
                    }

                    journalLines.add(new JournalLineRequest(
                            purchaseTaxAccountId,
                            line.getCostCenterId(),
                            "Input VAT Reversal (" + taxRate.getCode() + ") - " + bill.getBillNo(),
                            BigDecimal.ZERO,
                            line.getTaxAmount(),
                            null,
                            null
                    ));
                }

                // If inventory item and returnInventory is true, issue stock back to supplier
                if (Boolean.TRUE.equals(bill.getReturnInventory()) && line.getItemId() != null) {
                    itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).ifPresent(item -> {
                        if (item.getItemType() == ItemType.INVENTORY) {
                            Long whId = resolveWarehouseId(companyId, line.getWarehouseId());
                            stockService.issueStock(
                                    companyId,
                                    item.getId(),
                                    whId,
                                    line.getQuantity(),
                                    MovementType.PURCHASE_RETURN,
                                    StockSourceType.BILL,
                                    bill.getId(),
                                    line.getId(),
                                    null,
                                    BigDecimal.ZERO,
                                    bill.getBillDate()
                            );
                        }
                    });
                }
            }
        }

        String reference = bill.getBillNo();
        if (bill.getVendorInvoiceNo() != null && !bill.getVendorInvoiceNo().isBlank()) {
            reference += " / " + bill.getVendorInvoiceNo();
        }

        SourceDocumentPostingRequest postingRequest = new SourceDocumentPostingRequest(
                JournalSourceType.BILL,
                bill.getId(),
                bill.getBillDate(),
                reference,
                bill.getDocType() + " #" + bill.getBillNo() + " - " + vendor.getName(),
                bill.getCurrencyCode(),
                bill.getExchangeRate(),
                journalLines
        );

        JournalEntryDto postedEntry = postingService.postDocument(postingRequest);
        bill.setJournalEntryId(postedEntry.id());

        Bill saved = billRepository.save(bill);
        return mapToDtoWithVendor(saved, vendor);
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('BILL_VOID')")
    public BillDto voidBill(Long id, String reason) {
        Long companyId = CurrentUser.getCompanyId();

        Bill bill = billRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("BILL_NOT_FOUND", "Bill not found with id: " + id));

        if (bill.getStatus() == BillStatus.VOID) {
            throw new BusinessException("ALREADY_VOID", "Bill is already voided");
        }

        if (bill.getAmountPaid().compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessException("CANNOT_VOID_PAID_BILL", "Cannot void bill with payments allocated. Void payments first.");
        }

        LocalDate reversalDate = LocalDate.now();
        if (bill.getStatus() == BillStatus.APPROVED || bill.getStatus() == BillStatus.PARTIAL || bill.getStatus() == BillStatus.OVERDUE) {
            if (bill.getJournalEntryId() != null) {
                postingService.reverseJournalEntry(bill.getJournalEntryId(), reason != null ? reason : "Bill voided");
            }

            // Reverse stock receipt if inventory items were purchased or returned (using GL reversal date)
            if (bill.getDocType() == BillDocType.BILL) {
                for (BillLine line : bill.getLines()) {
                    if (line.getItemId() != null) {
                        itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).ifPresent(item -> {
                            if (item.getItemType() == ItemType.INVENTORY) {
                                Long whId = resolveWarehouseId(companyId, line.getWarehouseId());
                                stockService.issueStock(
                                        companyId,
                                        item.getId(),
                                        whId,
                                        line.getQuantity(),
                                        MovementType.PURCHASE_RETURN,
                                        StockSourceType.BILL,
                                        bill.getId(),
                                        line.getId(),
                                        null,
                                        BigDecimal.ZERO,
                                        reversalDate
                                );
                            }
                        });
                    }
                }
            } else if (bill.getDocType() == BillDocType.DEBIT_NOTE
                    && Boolean.TRUE.equals(bill.getReturnInventory())) {
                for (BillLine line : bill.getLines()) {
                    if (line.getItemId() != null) {
                        itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).ifPresent(item -> {
                            if (item.getItemType() == ItemType.INVENTORY) {
                                Long whId = resolveWarehouseId(companyId, line.getWarehouseId());
                                BigDecimal effectiveRate = (bill.getExchangeRate() != null && bill.getExchangeRate().compareTo(BigDecimal.ZERO) > 0)
                                        ? bill.getExchangeRate() : BigDecimal.ONE;
                                BigDecimal baseUnitCost = line.getUnitPrice().multiply(effectiveRate).setScale(4, RoundingMode.HALF_UP);
                                stockService.receiveStock(
                                        companyId,
                                        item.getId(),
                                        whId,
                                        line.getQuantity(),
                                        baseUnitCost,
                                        MovementType.PURCHASE,
                                        StockSourceType.BILL,
                                        bill.getId(),
                                        line.getId(),
                                        null,
                                        reversalDate
                                );
                            }
                        });
                    }
                }
            }
        }

        // Suffix vendorInvoiceNo so uk_vendor_inv permits re-entering the real supplier invoice number
        if (bill.getVendorInvoiceNo() != null && !bill.getVendorInvoiceNo().isBlank()) {
            String suffix = "-VOID-" + bill.getId();
            if (!bill.getVendorInvoiceNo().endsWith(suffix)) {
                int maxPrefixLen = Math.max(0, 50 - suffix.length());
                String base = bill.getVendorInvoiceNo().trim();
                if (base.length() > maxPrefixLen) {
                    base = base.substring(0, maxPrefixLen);
                }
                bill.setVendorInvoiceNo(base + suffix);
            }
        }

        bill.setStatus(BillStatus.VOID);
        bill.setBalanceDue(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));

        Bill saved = billRepository.save(bill);
        Vendor vendor = vendorRepository.findByCompanyIdAndId(companyId, bill.getVendorId()).orElse(null);
        return mapToDtoWithVendor(saved, vendor);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('BILL_VIEW')")
    public List<ReturnableBillLineDto> getReturnableLines(Long originalBillId) {
        Long companyId = CurrentUser.getCompanyId();
        Bill original = billRepository.findByCompanyIdAndId(companyId, originalBillId)
                .orElseThrow(() -> new BusinessException("BILL_NOT_FOUND", "Bill not found with id: " + originalBillId));

        if (original.getDocType() != BillDocType.BILL
                || original.getStatus() == BillStatus.DRAFT
                || original.getStatus() == BillStatus.VOID) {
            throw new BusinessException("INVALID_ORIGINAL_BILL",
                    "Debit notes can only be created against an approved purchase bill.");
        }

        java.util.Map<Long, BigDecimal> returnedMap = getReturnedQuantityMap(companyId, originalBillId, null);
        List<ReturnableBillLineDto> result = new ArrayList<>();
        for (BillLine line : original.getLines()) {
            BigDecimal origQty = line.getQuantity() != null ? line.getQuantity() : BigDecimal.ZERO;
            BigDecimal returnedQty = returnedMap.getOrDefault(line.getId(), BigDecimal.ZERO);
            BigDecimal remainingQty = origQty.subtract(returnedQty);
            if (remainingQty.compareTo(BigDecimal.ZERO) < 0) {
                remainingQty = BigDecimal.ZERO;
            }
            result.add(new ReturnableBillLineDto(
                    line.getId(),
                    line.getLineNo(),
                    line.getItemId(),
                    line.getAccountId(),
                    line.getWarehouseId(),
                    line.getDescription(),
                    origQty,
                    returnedQty,
                    remainingQty,
                    line.getUnitPrice(),
                    line.getTaxRateId(),
                    line.getCostCenterId()
            ));
        }
        return result;
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('BILL_APPROVE')")
    public BillDto refundDebitNote(Long debitNoteId, RefundDebitNoteRequest request) {
        Long companyId = CurrentUser.getCompanyId();

        if (bankAccountRepository == null || debitNoteRefundRepository == null) {
            throw new BusinessException("REFUND_NOT_CONFIGURED", "Refund repositories are not available.");
        }

        Bill debitNote = billRepository.findByCompanyIdAndId(companyId, debitNoteId)
                .orElseThrow(() -> new BusinessException("BILL_NOT_FOUND", "Debit note not found with id: " + debitNoteId));

        if (debitNote.getDocType() != BillDocType.DEBIT_NOTE) {
            throw new BusinessException("NOT_A_DEBIT_NOTE",
                    "Vendor refunds can only be recorded against DEBIT_NOTE documents. Document type: " + debitNote.getDocType());
        }

        if (debitNote.getStatus() != BillStatus.APPROVED && debitNote.getStatus() != BillStatus.PARTIAL) {
            throw new BusinessException("INVALID_STATUS",
                    "Only open approved debit notes (APPROVED or PARTIAL) can be refunded. Current status: " + debitNote.getStatus());
        }

        BigDecimal amount = request.amount().setScale(2, RoundingMode.HALF_UP);
        BigDecimal balanceDue = debitNote.getBalanceDue() != null ? debitNote.getBalanceDue() : BigDecimal.ZERO;
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("INVALID_AMOUNT", "Refund amount must be greater than zero.");
        }
        if (amount.compareTo(balanceDue) > 0) {
            throw new BusinessException("REFUND_EXCEEDS_BALANCE",
                    "Refund amount (" + amount + ") exceeds remaining debit note balance (" + balanceDue + ").");
        }

        BankAccount bankAccount = bankAccountRepository.findByCompanyIdAndId(companyId, request.bankAccountId())
                .orElseThrow(() -> new BusinessException("BANK_ACCOUNT_NOT_FOUND",
                        "Bank / cash account not found with id: " + request.bankAccountId()));
        if (Boolean.FALSE.equals(bankAccount.getIsActive())) {
            throw new BusinessException("BANK_ACCOUNT_INACTIVE",
                    "Selected bank / cash account is inactive: " + bankAccount.getName());
        }
        if (bankAccount.getCurrencyCode() != null && debitNote.getCurrencyCode() != null
                && !bankAccount.getCurrencyCode().equalsIgnoreCase(debitNote.getCurrencyCode())) {
            throw new BusinessException("REFUND_CURRENCY_MISMATCH",
                    "Bank account currency (" + bankAccount.getCurrencyCode()
                            + ") does not match debit note currency (" + debitNote.getCurrencyCode() + ").");
        }

        Vendor vendor = vendorRepository.findByCompanyIdAndId(companyId, debitNote.getVendorId())
                .orElseThrow(() -> new BusinessException("VENDOR_NOT_FOUND",
                        "Vendor not found with id: " + debitNote.getVendorId()));

        String refSuffix = (request.reference() != null && !request.reference().isBlank())
                ? " (" + request.reference().trim() + ")" : "";
        List<JournalLineRequest> journalLines = List.of(
                new JournalLineRequest(
                        bankAccount.getGlAccountId(),
                        null,
                        "Vendor Refund - " + vendor.getName() + " (#" + debitNote.getBillNo() + ")" + refSuffix,
                        amount,
                        BigDecimal.ZERO,
                        null,
                        null
                ),
                new JournalLineRequest(
                        vendor.getApAccountId(),
                        null,
                        "Refund - Debit Note #" + debitNote.getBillNo() + refSuffix,
                        BigDecimal.ZERO,
                        amount,
                        PartyType.VENDOR,
                        vendor.getId()
                )
        );

        SourceDocumentPostingRequest postingRequest = new SourceDocumentPostingRequest(
                JournalSourceType.BILL,
                debitNote.getId(),
                request.refundDate(),
                debitNote.getBillNo(),
                "Vendor Refund for Debit Note " + debitNote.getBillNo() + " - " + vendor.getName() + refSuffix,
                debitNote.getCurrencyCode(),
                debitNote.getExchangeRate(),
                journalLines
        );

        JournalEntryDto postedJe = postingService.postDocument(postingRequest);

        DebitNoteRefund refund = new DebitNoteRefund();
        refund.setCompanyId(companyId);
        refund.setDebitNoteId(debitNote.getId());
        refund.setBankAccountId(bankAccount.getId());
        refund.setJournalEntryId(postedJe.id());
        refund.setRefundDate(request.refundDate());
        refund.setAmount(amount);
        refund.setPaymentMethod(request.paymentMethod());
        refund.setReference(request.reference() != null ? request.reference().trim() : null);
        refund.setNotes(request.notes() != null ? request.notes().trim() : null);
        debitNoteRefundRepository.save(refund);

        BigDecimal prevPaid = debitNote.getAmountPaid() != null ? debitNote.getAmountPaid() : BigDecimal.ZERO;
        BigDecimal newPaid = prevPaid.add(amount).setScale(2, RoundingMode.HALF_UP);
        BigDecimal newBalance = debitNote.getTotal().subtract(newPaid).setScale(2, RoundingMode.HALF_UP);
        if (newBalance.compareTo(BigDecimal.ZERO) < 0) {
            newBalance = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        debitNote.setAmountPaid(newPaid);
        debitNote.setBalanceDue(newBalance);
        debitNote.setStatus(newBalance.compareTo(BigDecimal.ZERO) == 0 ? BillStatus.PAID : BillStatus.PARTIAL);

        Bill saved = billRepository.save(debitNote);
        return mapToDtoWithVendor(saved, vendor);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('BILL_VIEW')")
    public List<DebitNoteRefundDto> getDebitNoteRefunds(Long debitNoteId) {
        Long companyId = CurrentUser.getCompanyId();
        if (debitNoteRefundRepository == null) {
            return List.of();
        }
        billRepository.findByCompanyIdAndId(companyId, debitNoteId)
                .orElseThrow(() -> new BusinessException("BILL_NOT_FOUND", "Debit note not found with id: " + debitNoteId));

        List<DebitNoteRefund> refunds = debitNoteRefundRepository
                .findByCompanyIdAndDebitNoteIdOrderByRefundDateDescIdDesc(companyId, debitNoteId);
        List<DebitNoteRefundDto> dtos = new ArrayList<>();
        for (DebitNoteRefund r : refunds) {
            String bankName = null;
            if (bankAccountRepository != null) {
                bankName = bankAccountRepository.findByCompanyIdAndId(companyId, r.getBankAccountId())
                        .map(BankAccount::getName)
                        .orElse(null);
            }
            dtos.add(new DebitNoteRefundDto(
                    r.getId(),
                    r.getDebitNoteId(),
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
    @PreAuthorize("hasAuthority('BILL_APPROVE')")
    public BillDto applyDebitNote(Long debitNoteId, ApplyDebitNoteRequest request) {
        Long companyId = CurrentUser.getCompanyId();

        if (debitNoteApplicationRepository == null) {
            throw new BusinessException("APPLICATION_NOT_CONFIGURED", "Debit note application repository is not available.");
        }

        Bill debitNote = billRepository.findByCompanyIdAndId(companyId, debitNoteId)
                .orElseThrow(() -> new BusinessException("BILL_NOT_FOUND", "Debit note not found with id: " + debitNoteId));

        if (debitNote.getDocType() != BillDocType.DEBIT_NOTE) {
            throw new BusinessException("NOT_A_DEBIT_NOTE",
                    "Only DEBIT_NOTE documents can be applied. Document type: " + debitNote.getDocType());
        }
        if (debitNote.getStatus() != BillStatus.APPROVED && debitNote.getStatus() != BillStatus.PARTIAL) {
            throw new BusinessException("INVALID_STATUS",
                    "Debit note must be open (APPROVED or PARTIAL) to apply. Current status: " + debitNote.getStatus());
        }

        Bill targetBill = billRepository.findByCompanyIdAndId(companyId, request.billId())
                .orElseThrow(() -> new BusinessException("BILL_NOT_FOUND", "Target bill not found with id: " + request.billId()));

        if (targetBill.getDocType() != BillDocType.BILL) {
            throw new BusinessException("INVALID_TARGET_DOCUMENT",
                    "Debit note can only be applied to a BILL, not " + targetBill.getDocType());
        }
        if (targetBill.getStatus() != BillStatus.APPROVED
                && targetBill.getStatus() != BillStatus.PARTIAL
                && targetBill.getStatus() != BillStatus.OVERDUE) {
            throw new BusinessException("INVALID_BILL_STATUS",
                    "Target bill #" + targetBill.getBillNo() + " is not open (status: " + targetBill.getStatus() + ").");
        }
        if (!debitNote.getVendorId().equals(targetBill.getVendorId())) {
            throw new BusinessException("VENDOR_MISMATCH",
                    "Debit note and target bill must belong to the same vendor.");
        }
        if (debitNote.getCurrencyCode() != null && targetBill.getCurrencyCode() != null
                && !debitNote.getCurrencyCode().equalsIgnoreCase(targetBill.getCurrencyCode())) {
            throw new BusinessException("CURRENCY_MISMATCH",
                    "Debit note currency (" + debitNote.getCurrencyCode() + ") does not match bill currency (" + targetBill.getCurrencyCode() + ").");
        }

        BigDecimal amount = request.amount().setScale(2, RoundingMode.HALF_UP);
        BigDecimal dnBalance = debitNote.getBalanceDue() != null ? debitNote.getBalanceDue() : BigDecimal.ZERO;
        BigDecimal billBalance = targetBill.getBalanceDue() != null ? targetBill.getBalanceDue() : BigDecimal.ZERO;

        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("INVALID_AMOUNT", "Application amount must be greater than zero.");
        }
        if (amount.compareTo(dnBalance) > 0) {
            throw new BusinessException("APPLICATION_EXCEEDS_DEBIT_BALANCE",
                    "Amount (" + amount + ") exceeds remaining debit note balance (" + dnBalance + ").");
        }
        if (amount.compareTo(billBalance) > 0) {
            throw new BusinessException("APPLICATION_EXCEEDS_BILL_BALANCE",
                    "Amount (" + amount + ") exceeds bill #" + targetBill.getBillNo() + " balance due (" + billBalance + ").");
        }

        // Update Debit Note balances
        BigDecimal dnPaid = (debitNote.getAmountPaid() != null ? debitNote.getAmountPaid() : BigDecimal.ZERO)
                .add(amount).setScale(2, RoundingMode.HALF_UP);
        BigDecimal dnNewBal = debitNote.getTotal().subtract(dnPaid).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        debitNote.setAmountPaid(dnPaid);
        debitNote.setBalanceDue(dnNewBal);
        debitNote.setStatus(dnNewBal.compareTo(BigDecimal.ZERO) == 0 ? BillStatus.PAID : BillStatus.PARTIAL);

        // Update Target Bill balances
        BigDecimal billPaid = (targetBill.getAmountPaid() != null ? targetBill.getAmountPaid() : BigDecimal.ZERO)
                .add(amount).setScale(2, RoundingMode.HALF_UP);
        BigDecimal billNewBal = targetBill.getTotal().subtract(billPaid).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        targetBill.setAmountPaid(billPaid);
        targetBill.setBalanceDue(billNewBal);
        targetBill.setStatus(billNewBal.compareTo(BigDecimal.ZERO) == 0 ? BillStatus.PAID : BillStatus.PARTIAL);

        billRepository.save(targetBill);
        Bill savedDn = billRepository.save(debitNote);

        DebitNoteApplication app = new DebitNoteApplication();
        app.setCompanyId(companyId);
        app.setDebitNoteId(debitNote.getId());
        app.setBillId(targetBill.getId());
        app.setAppliedDate(request.appliedDate());
        app.setAmount(amount);
        app.setNotes(request.notes() != null ? request.notes().trim() : null);
        debitNoteApplicationRepository.save(app);

        Vendor vendor = vendorRepository.findByCompanyIdAndId(companyId, debitNote.getVendorId()).orElse(null);
        return mapToDtoWithVendor(savedDn, vendor);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('BILL_VIEW')")
    public List<DebitNoteApplicationDto> getDebitNoteApplications(Long documentId) {
        Long companyId = CurrentUser.getCompanyId();
        if (debitNoteApplicationRepository == null) {
            return List.of();
        }
        billRepository.findByCompanyIdAndId(companyId, documentId)
                .orElseThrow(() -> new BusinessException("BILL_NOT_FOUND", "Document not found with id: " + documentId));

        List<DebitNoteApplication> apps = debitNoteApplicationRepository.findByCompanyIdAndDocumentId(companyId, documentId);
        List<DebitNoteApplicationDto> dtos = new ArrayList<>();
        for (DebitNoteApplication a : apps) {
            String dnNo = billRepository.findByCompanyIdAndId(companyId, a.getDebitNoteId())
                    .map(Bill::getBillNo).orElse("#" + a.getDebitNoteId());
            String billNo = billRepository.findByCompanyIdAndId(companyId, a.getBillId())
                    .map(Bill::getBillNo).orElse("#" + a.getBillId());
            dtos.add(new DebitNoteApplicationDto(
                    a.getId(), a.getDebitNoteId(), dnNo, a.getBillId(), billNo,
                    a.getAppliedDate(), a.getAmount(), a.getNotes()
            ));
        }
        return dtos;
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('BILL_APPROVE')")
    public BillDto unapplyDebitNote(Long debitNoteId, Long applicationId) {
        Long companyId = CurrentUser.getCompanyId();
        if (debitNoteApplicationRepository == null) {
            throw new BusinessException("APPLICATION_NOT_CONFIGURED", "Debit note application repository is not available.");
        }

        DebitNoteApplication app = debitNoteApplicationRepository.findByCompanyIdAndId(companyId, applicationId)
                .orElseThrow(() -> new BusinessException("APPLICATION_NOT_FOUND", "Application not found with id: " + applicationId));

        if (!app.getDebitNoteId().equals(debitNoteId) && !app.getBillId().equals(debitNoteId)) {
            throw new BusinessException("APPLICATION_MISMATCH", "Application does not belong to document id: " + debitNoteId);
        }

        Bill dn = billRepository.findByCompanyIdAndId(companyId, app.getDebitNoteId())
                .orElseThrow(() -> new BusinessException("BILL_NOT_FOUND", "Debit note not found"));
        Bill bill = billRepository.findByCompanyIdAndId(companyId, app.getBillId())
                .orElseThrow(() -> new BusinessException("BILL_NOT_FOUND", "Bill not found"));

        BigDecimal amt = app.getAmount();
        BigDecimal dnPaid = (dn.getAmountPaid() != null ? dn.getAmountPaid() : BigDecimal.ZERO)
                .subtract(amt).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal dnBal = dn.getTotal().subtract(dnPaid).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        dn.setAmountPaid(dnPaid);
        dn.setBalanceDue(dnBal);
        dn.setStatus(dnPaid.compareTo(BigDecimal.ZERO) > 0 ? BillStatus.PARTIAL : BillStatus.APPROVED);

        BigDecimal billPaid = (bill.getAmountPaid() != null ? bill.getAmountPaid() : BigDecimal.ZERO)
                .subtract(amt).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal billBal = bill.getTotal().subtract(billPaid).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        bill.setAmountPaid(billPaid);
        bill.setBalanceDue(billBal);
        bill.setStatus(billPaid.compareTo(BigDecimal.ZERO) > 0
                ? BillStatus.PARTIAL
                : (bill.getDueDate() != null && bill.getDueDate().isBefore(LocalDate.now()) ? BillStatus.OVERDUE : BillStatus.APPROVED));

        billRepository.save(bill);
        Bill savedDn = billRepository.save(dn);
        debitNoteApplicationRepository.delete(app);

        Bill returnDoc = savedDn.getId().equals(debitNoteId) ? savedDn : bill;
        Vendor vendor = vendorRepository.findByCompanyIdAndId(companyId, returnDoc.getVendorId()).orElse(null);
        return mapToDtoWithVendor(returnDoc, vendor);
    }

    private java.util.Map<Long, BigDecimal> getReturnedQuantityMap(Long companyId, Long originalBillId, Long excludeBillId) {
        java.util.Map<Long, BigDecimal> returnedMap = new java.util.HashMap<>();
        List<Object[]> rows = billRepository.sumDebitedQuantitiesByOriginalLine(companyId, originalBillId, excludeBillId);
        if (rows != null) {
            for (Object[] row : rows) {
                if (row != null && row.length >= 2 && row[0] instanceof Long lineId && row[1] != null) {
                    BigDecimal qty = row[1] instanceof BigDecimal bd ? bd : new BigDecimal(row[1].toString());
                    returnedMap.put(lineId, qty);
                }
            }
        }
        return returnedMap;
    }

    private void validateAndBindOriginalBill(Long companyId, Bill debitNote, BillRequest request, Long excludeBillId) {
        Bill original = billRepository.findByCompanyIdAndId(companyId, request.originalBillId())
                .orElseThrow(() -> new BusinessException("ORIGINAL_BILL_NOT_FOUND",
                        "Original bill not found with id: " + request.originalBillId()));

        if (original.getDocType() != BillDocType.BILL) {
            throw new BusinessException("INVALID_ORIGINAL_BILL",
                    "Debit note must reference a BILL, not " + original.getDocType());
        }
        if (original.getStatus() == BillStatus.DRAFT || original.getStatus() == BillStatus.VOID) {
            throw new BusinessException("INVALID_ORIGINAL_BILL",
                    "Original bill must be approved (not DRAFT or VOID). Current status: " + original.getStatus());
        }

        debitNote.setOriginalBillId(original.getId());
        debitNote.setOriginalBillNo(original.getBillNo());
        debitNote.setVendorId(original.getVendorId());
        debitNote.setCurrencyCode(original.getCurrencyCode());
        debitNote.setExchangeRate(original.getExchangeRate());

        java.util.Map<Long, BillLine> originalLinesById = new java.util.HashMap<>();
        for (BillLine ol : original.getLines()) {
            originalLinesById.put(ol.getId(), ol);
        }

        java.util.Map<Long, BigDecimal> returnedMap = getReturnedQuantityMap(companyId, original.getId(), excludeBillId);
        java.util.Map<Long, BigDecimal> requestedByOriginalLine = new java.util.HashMap<>();

        for (BillLineRequest lr : request.lines()) {
            if (lr.originalBillLineId() == null) {
                throw new BusinessException("ORIGINAL_LINE_REQUIRED",
                        "When referencing original bill " + original.getBillNo()
                                + ", every debit note line must reference an original bill line.");
            }
            BillLine origLine = originalLinesById.get(lr.originalBillLineId());
            if (origLine == null) {
                throw new BusinessException("ORIGINAL_LINE_NOT_FOUND",
                        "Original bill line " + lr.originalBillLineId() + " does not belong to bill " + original.getBillNo());
            }
            if (lr.unitPrice() != null && origLine.getUnitPrice() != null
                    && lr.unitPrice().compareTo(origLine.getUnitPrice()) > 0) {
                throw new BusinessException("DEBIT_PRICE_EXCEEDS_ORIGINAL",
                        "Debit note unit price (" + lr.unitPrice() + ") for '" + origLine.getDescription()
                                + "' exceeds original bill unit price (" + origLine.getUnitPrice() + ").");
            }
            BigDecimal newTotal = requestedByOriginalLine
                    .getOrDefault(origLine.getId(), BigDecimal.ZERO)
                    .add(lr.quantity());
            requestedByOriginalLine.put(origLine.getId(), newTotal);

            BigDecimal alreadyReturned = returnedMap.getOrDefault(origLine.getId(), BigDecimal.ZERO);
            BigDecimal remaining = origLine.getQuantity().subtract(alreadyReturned);
            if (newTotal.compareTo(remaining) > 0) {
                throw new BusinessException("DEBIT_QTY_EXCEEDS_PURCHASED",
                        "Return quantity (" + newTotal.stripTrailingZeros().toPlainString() + ") for '" + origLine.getDescription()
                                + "' exceeds remaining returnable quantity (" + remaining.stripTrailingZeros().toPlainString()
                                + " of " + origLine.getQuantity().stripTrailingZeros().toPlainString() + " purchased).");
            }
        }
    }

    private void validateReturnQuantitiesForPosting(Long companyId, Bill debitNote) {
        Bill original = billRepository.findByCompanyIdAndId(companyId, debitNote.getOriginalBillId())
                .orElseThrow(() -> new BusinessException("ORIGINAL_BILL_NOT_FOUND",
                        "Original bill not found with id: " + debitNote.getOriginalBillId()));

        java.util.Map<Long, BillLine> originalLinesById = new java.util.HashMap<>();
        for (BillLine ol : original.getLines()) {
            originalLinesById.put(ol.getId(), ol);
        }
        java.util.Map<Long, BigDecimal> returnedMap = getReturnedQuantityMap(companyId, original.getId(), debitNote.getId());
        java.util.Map<Long, BigDecimal> currentByOriginalLine = new java.util.HashMap<>();

        for (BillLine line : debitNote.getLines()) {
            if (line.getOriginalBillLineId() == null) {
                throw new BusinessException("ORIGINAL_LINE_REQUIRED",
                        "When referencing original bill " + original.getBillNo()
                                + ", every debit note line must reference an original bill line.");
            }
            BillLine origLine = originalLinesById.get(line.getOriginalBillLineId());
            if (origLine == null) {
                throw new BusinessException("ORIGINAL_LINE_NOT_FOUND",
                        "Original bill line " + line.getOriginalBillLineId() + " not found on bill " + original.getBillNo());
            }
            if (line.getUnitPrice() != null && origLine.getUnitPrice() != null
                    && line.getUnitPrice().compareTo(origLine.getUnitPrice()) > 0) {
                throw new BusinessException("DEBIT_PRICE_EXCEEDS_ORIGINAL",
                        "Debit note unit price (" + line.getUnitPrice() + ") for '" + origLine.getDescription()
                                + "' exceeds original bill unit price (" + origLine.getUnitPrice() + ").");
            }
            BigDecimal newTotal = currentByOriginalLine
                    .getOrDefault(origLine.getId(), BigDecimal.ZERO)
                    .add(line.getQuantity());
            currentByOriginalLine.put(origLine.getId(), newTotal);

            BigDecimal remaining = origLine.getQuantity().subtract(returnedMap.getOrDefault(origLine.getId(), BigDecimal.ZERO));
            if (newTotal.compareTo(remaining) > 0) {
                throw new BusinessException("DEBIT_QTY_EXCEEDS_PURCHASED",
                        "Return quantity (" + newTotal.stripTrailingZeros().toPlainString() + ") for '" + origLine.getDescription()
                                + "' exceeds remaining returnable quantity (" + remaining.stripTrailingZeros().toPlainString() + ").");
            }
        }

        BigDecimal alreadyDebitedAmt = billRepository.sumDebitedAmountByOriginalBill(
                companyId, original.getId(), debitNote.getId());
        if (alreadyDebitedAmt == null) {
            alreadyDebitedAmt = BigDecimal.ZERO;
        }
        BigDecimal currentTotal = debitNote.getTotal() != null ? debitNote.getTotal() : BigDecimal.ZERO;
        BigDecimal origTotal = original.getTotal() != null ? original.getTotal() : BigDecimal.ZERO;
        if (alreadyDebitedAmt.add(currentTotal).compareTo(origTotal) > 0) {
            throw new BusinessException("DEBIT_AMOUNT_EXCEEDS_ORIGINAL",
                    "Cumulative debited amount (" + alreadyDebitedAmt.add(currentTotal)
                            + ") exceeds original bill total (" + origTotal + ").");
        }
    }

    private void populateAndCalculateLines(Bill bill, List<BillLineRequest> lineRequests, Long companyId) {
        short lineNo = 1;
        List<TaxCalculator.CalculatedLine> calculatedLines = new ArrayList<>();

        for (BillLineRequest lr : lineRequests) {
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
                    BigDecimal.ZERO,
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

            BillLine line = new BillLine();
            line.setLineNo(lineNo++);
            line.setItemId(lr.itemId());
            line.setDescription(lr.description());
            line.setQuantity(lr.quantity());
            line.setUnitPrice(lr.unitPrice().setScale(2, RoundingMode.HALF_UP));
            line.setTaxRateId(lr.taxRateId());
            line.setTaxAmount(calc.taxAmount());
            line.setLineTotal(calc.lineTotal());
            line.setAccountId(lr.accountId());
            line.setWarehouseId(lr.warehouseId());
            line.setCostCenterId(lr.costCenterId());
            line.setOriginalBillLineId(lr.originalBillLineId());

            bill.addLine(line);
        }

        TaxCalculator.CalculatedDocumentTotals totals = taxCalculator.calculateDocumentTotals(calculatedLines);
        bill.setSubtotal(totals.subtotal());
        bill.setTaxTotal(totals.taxTotal());
        bill.setTotal(totals.grandTotal());
        bill.setAmountPaid(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        bill.setBalanceDue(totals.grandTotal());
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

    private BillDto mapToDtoWithVendor(Bill bill, Vendor vendor) {
        BillDto base = purchasesMapper.toBillDto(bill);
        return new BillDto(
                base.id(),
                base.companyId(),
                base.billNo(),
                base.vendorInvoiceNo(),
                base.docType(),
                base.vendorId(),
                vendor != null ? vendor.getName() : null,
                vendor != null ? vendor.getCode() : null,
                base.billDate(),
                base.dueDate(),
                base.currencyCode(),
                base.exchangeRate(),
                base.subtotal(),
                base.taxTotal(),
                base.total(),
                base.amountPaid(),
                base.balanceDue(),
                base.status(),
                base.journalEntryId(),
                base.notes(),
                base.lines(),
                base.originalBillId(),
                base.originalBillNo(),
                base.returnReason(),
                base.returnInventory()
        );
    }
}
