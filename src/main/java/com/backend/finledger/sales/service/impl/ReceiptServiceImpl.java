package com.backend.finledger.sales.service.impl;

import com.backend.finledger.banking.entity.BankAccount;
import com.backend.finledger.banking.repository.BankAccountRepository;
import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.DocType;
import com.backend.finledger.common.NumberSeriesService;
import com.backend.finledger.common.PageResponse;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.currency.entity.ExchangeRate;
import com.backend.finledger.currency.repository.ExchangeRateRepository;
import com.backend.finledger.ledger.entity.Account;
import com.backend.finledger.ledger.entity.AccountType;
import com.backend.finledger.ledger.entity.JournalSourceType;
import com.backend.finledger.ledger.entity.PartyType;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.ledger.repository.JournalLineRepository;
import com.backend.finledger.ledger.service.PostingService;
import com.backend.finledger.ledger.dto.JournalEntryDto;
import com.backend.finledger.ledger.dto.JournalLineRequest;
import com.backend.finledger.ledger.dto.SourceDocumentPostingRequest;
import com.backend.finledger.sales.dto.*;
import com.backend.finledger.sales.entity.Customer;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceDocType;
import com.backend.finledger.sales.entity.InvoiceStatus;
import com.backend.finledger.sales.entity.PaymentMethod;
import com.backend.finledger.sales.entity.Receipt;
import com.backend.finledger.sales.entity.ReceiptAllocation;
import com.backend.finledger.sales.entity.ReceiptStatus;
import com.backend.finledger.sales.mapper.SalesMapper;
import com.backend.finledger.sales.repository.CustomerRepository;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.sales.repository.ReceiptRepository;
import com.backend.finledger.sales.service.ReceiptService;
import com.backend.finledger.security.CurrentUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

@Service
public class ReceiptServiceImpl implements ReceiptService {

    private final ReceiptRepository receiptRepository;
    private final CustomerRepository customerRepository;
    private final InvoiceRepository invoiceRepository;
    private final BankAccountRepository bankAccountRepository;
    private final CompanyRepository companyRepository;
    private final PostingService postingService;
    private final NumberSeriesService numberSeriesService;
    private final SalesMapper salesMapper;
    private final AccountRepository accountRepository;
    private final JournalLineRepository journalLineRepository;
    private final ExchangeRateRepository exchangeRateRepository;

    public ReceiptServiceImpl(ReceiptRepository receiptRepository,
                              CustomerRepository customerRepository,
                              InvoiceRepository invoiceRepository,
                              BankAccountRepository bankAccountRepository,
                              CompanyRepository companyRepository,
                              PostingService postingService,
                              NumberSeriesService numberSeriesService,
                              SalesMapper salesMapper) {
        this(receiptRepository, customerRepository, invoiceRepository, bankAccountRepository,
                companyRepository, postingService, numberSeriesService, salesMapper, null, null, null);
    }

    @Autowired
    public ReceiptServiceImpl(ReceiptRepository receiptRepository,
                              CustomerRepository customerRepository,
                              InvoiceRepository invoiceRepository,
                              BankAccountRepository bankAccountRepository,
                              CompanyRepository companyRepository,
                              PostingService postingService,
                              NumberSeriesService numberSeriesService,
                              SalesMapper salesMapper,
                              AccountRepository accountRepository,
                              JournalLineRepository journalLineRepository,
                              ExchangeRateRepository exchangeRateRepository) {
        this.receiptRepository = receiptRepository;
        this.customerRepository = customerRepository;
        this.invoiceRepository = invoiceRepository;
        this.bankAccountRepository = bankAccountRepository;
        this.companyRepository = companyRepository;
        this.postingService = postingService;
        this.numberSeriesService = numberSeriesService;
        this.salesMapper = salesMapper;
        this.accountRepository = accountRepository;
        this.journalLineRepository = journalLineRepository;
        this.exchangeRateRepository = exchangeRateRepository;
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('RECEIPT_CREATE')")
    public ReceiptDto createReceipt(ReceiptRequest request) {
        Long companyId = CurrentUser.getCompanyId();

        Customer customer = customerRepository.findByCompanyIdAndId(companyId, request.customerId())
                .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND", "Customer not found with id: " + request.customerId()));

        BankAccount bankAccount = bankAccountRepository.findByCompanyIdAndId(companyId, request.bankAccountId())
                .orElseThrow(() -> new BusinessException("BANK_ACCOUNT_NOT_FOUND", "Bank account not found with id: " + request.bankAccountId()));

        if (Boolean.FALSE.equals(bankAccount.getIsActive())) {
            throw new BusinessException("BANK_ACCOUNT_INACTIVE", "Bank account is inactive: " + bankAccount.getName());
        }

        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new BusinessException("COMPANY_NOT_FOUND", "Company not found"));

        String currency = request.currencyCode() != null ? request.currencyCode() : customer.getCurrencyCode();
        if (currency == null) {
            currency = company.getBaseCurrency();
        }
        BigDecimal exchangeRate = resolveExchangeRate(companyId, currency, company.getBaseCurrency(),
                request.receiptDate(), request.exchangeRate());

        Receipt receipt = new Receipt();
        receipt.setCompanyId(companyId);
        receipt.setCustomerId(customer.getId());
        receipt.setReceiptDate(request.receiptDate());
        receipt.setBankAccountId(bankAccount.getId());
        receipt.setPaymentMethod(request.paymentMethod());
        receipt.setReference(request.reference());
        receipt.setCurrencyCode(currency);
        receipt.setExchangeRate(exchangeRate);
        receipt.setAmount(request.amount().setScale(2, RoundingMode.HALF_UP));

        BigDecimal totalAllocated = BigDecimal.ZERO;
        BigDecimal arAllocatedBase = BigDecimal.ZERO;
        Set<Long> seenInvoiceIds = new HashSet<>();

        if (request.allocations() != null && !request.allocations().isEmpty()) {
            for (ReceiptAllocationRequest ar : request.allocations()) {
                if (!seenInvoiceIds.add(ar.invoiceId())) {
                    throw new BusinessException("DUPLICATE_ALLOCATION", "Duplicate allocation for invoice id: " + ar.invoiceId());
                }

                Invoice invoice = invoiceRepository.findByCompanyIdAndId(companyId, ar.invoiceId())
                        .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Invoice not found with id: " + ar.invoiceId()));

                if (!invoice.getCustomerId().equals(customer.getId())) {
                    throw new BusinessException("INVOICE_CUSTOMER_MISMATCH",
                            "Invoice #" + invoice.getInvoiceNo() + " does not belong to customer " + customer.getName());
                }

                if (invoice.getStatus() == InvoiceStatus.DRAFT || invoice.getStatus() == InvoiceStatus.VOID) {
                    throw new BusinessException("INVALID_INVOICE_STATUS",
                            "Cannot allocate payment to invoice #" + invoice.getInvoiceNo() + " with status: " + invoice.getStatus());
                }

                if (invoice.getDocType() == InvoiceDocType.CREDIT_NOTE) {
                    throw new BusinessException("INVALID_DOCUMENT_TYPE",
                            "Cannot allocate a receipt to credit note #" + invoice.getInvoiceNo());
                }

                if (invoice.getCurrencyCode() != null && !invoice.getCurrencyCode().equalsIgnoreCase(currency)) {
                    throw new BusinessException("CURRENCY_MISMATCH",
                            "Receipt currency (" + currency + ") does not match invoice #" + invoice.getInvoiceNo()
                            + " currency (" + invoice.getCurrencyCode() + ")");
                }

                BigDecimal allocAmount = ar.amount().setScale(2, RoundingMode.HALF_UP);
                if (allocAmount.compareTo(invoice.getBalanceDue()) > 0) {
                    throw new BusinessException("OVER_ALLOCATION",
                            "Allocation amount (" + allocAmount + ") exceeds invoice #" + invoice.getInvoiceNo() + " balance due (" + invoice.getBalanceDue() + ")");
                }

                totalAllocated = totalAllocated.add(allocAmount);
                BigDecimal invRate = invoice.getCurrencyCode() != null
                        && invoice.getCurrencyCode().equalsIgnoreCase(currency)
                        && invoice.getExchangeRate() != null
                        && invoice.getExchangeRate().compareTo(BigDecimal.ZERO) > 0
                        ? invoice.getExchangeRate()
                        : exchangeRate;
                arAllocatedBase = arAllocatedBase.add(allocAmount.multiply(invRate).setScale(2, RoundingMode.HALF_UP));

                BigDecimal newPaid = invoice.getAmountPaid().add(allocAmount).setScale(2, RoundingMode.HALF_UP);
                BigDecimal newDue = invoice.getBalanceDue().subtract(allocAmount).setScale(2, RoundingMode.HALF_UP);
                invoice.setAmountPaid(newPaid);
                invoice.setBalanceDue(newDue);

                if (newDue.compareTo(BigDecimal.ZERO) == 0) {
                    invoice.setStatus(InvoiceStatus.PAID);
                } else {
                    invoice.setStatus(InvoiceStatus.PARTIAL);
                }

                invoiceRepository.save(invoice);

                ReceiptAllocation allocation = new ReceiptAllocation(receipt, invoice.getId(), allocAmount);
                receipt.addAllocation(allocation);
            }
        }

        if (totalAllocated.compareTo(receipt.getAmount()) > 0) {
            throw new BusinessException("EXCEEDS_RECEIPT_AMOUNT",
                    "Total allocated (" + totalAllocated + ") cannot exceed receipt amount (" + receipt.getAmount() + ")");
        }

        BigDecimal unapplied = receipt.getAmount().subtract(totalAllocated).setScale(2, RoundingMode.HALF_UP);
        receipt.setUnappliedAmount(unapplied);

        String receiptNo = numberSeriesService.generateNextNumber(companyId, DocType.RECEIPT);
        receipt.setReceiptNo(receiptNo);
        receipt.setStatus(ReceiptStatus.POSTED);
        receipt = receiptRepository.save(receipt);

        BigDecimal bankBaseDebit = receipt.getAmount().multiply(exchangeRate).setScale(2, RoundingMode.HALF_UP);
        BigDecimal arBaseCredit = arAllocatedBase
                .add(unapplied.multiply(exchangeRate).setScale(2, RoundingMode.HALF_UP))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal fxDiff = bankBaseDebit.subtract(arBaseCredit).setScale(2, RoundingMode.HALF_UP);

        List<JournalLineRequest> journalLines = new ArrayList<>();
        journalLines.add(new JournalLineRequest(
                bankAccount.getGlAccountId(),
                null,
                "Receipt #" + receipt.getReceiptNo() + " via " + receipt.getPaymentMethod(),
                receipt.getAmount(),
                BigDecimal.ZERO,
                null,
                null,
                bankBaseDebit,
                BigDecimal.ZERO
        ));
        journalLines.add(new JournalLineRequest(
                customer.getArAccountId(),
                null,
                "Receipt #" + receipt.getReceiptNo() + " - " + customer.getName(),
                BigDecimal.ZERO,
                receipt.getAmount(),
                PartyType.CUSTOMER,
                customer.getId(),
                BigDecimal.ZERO,
                arBaseCredit
        ));

        if (fxDiff.compareTo(BigDecimal.ZERO) > 0) {
            // Bank received more base currency than original AR -> Realized FX Gain
            Long fxGainAccountId = resolveFxAccountId(companyId, true);
            journalLines.add(new JournalLineRequest(
                    fxGainAccountId,
                    null,
                    "Realized FX Gain on Receipt #" + receipt.getReceiptNo(),
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    null,
                    null,
                    BigDecimal.ZERO,
                    fxDiff
            ));
        } else if (fxDiff.compareTo(BigDecimal.ZERO) < 0) {
            // Bank received less base currency than original AR -> Realized FX Loss
            Long fxLossAccountId = resolveFxAccountId(companyId, false);
            journalLines.add(new JournalLineRequest(
                    fxLossAccountId,
                    null,
                    "Realized FX Loss on Receipt #" + receipt.getReceiptNo(),
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    null,
                    null,
                    fxDiff.abs(),
                    BigDecimal.ZERO
            ));
        }

        SourceDocumentPostingRequest postingRequest = new SourceDocumentPostingRequest(
                JournalSourceType.RECEIPT,
                receipt.getId(),
                receipt.getReceiptDate(),
                receipt.getReceiptNo(),
                "Customer Receipt " + receipt.getReceiptNo() + " - " + customer.getName(),
                receipt.getCurrencyCode(),
                receipt.getExchangeRate(),
                journalLines
        );

        JournalEntryDto postedJournal = postingService.postDocument(postingRequest);
        receipt.setJournalEntryId(postedJournal.id());

        Receipt saved = receiptRepository.save(receipt);
        return mapToDto(saved, customer, bankAccount);
    }

    @Override
    @Transactional
    @PreAuthorize("hasAuthority('RECEIPT_VOID')")
    public ReceiptDto voidReceipt(Long id, String reason) {
        Long companyId = CurrentUser.getCompanyId();

        Receipt receipt = receiptRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("RECEIPT_NOT_FOUND", "Receipt not found with id: " + id));

        if (receipt.getStatus() == ReceiptStatus.VOID) {
            throw new BusinessException("ALREADY_VOID", "Receipt is already void");
        }

        if (receipt.getJournalEntryId() != null && journalLineRepository != null
                && journalLineRepository.countReconciledLinesByJournalEntryId(companyId, receipt.getJournalEntryId()) > 0) {
            throw new BusinessException("RECEIPT_RECONCILED",
                    "Cannot void receipt " + receipt.getReceiptNo() + " because its journal entry is bank-reconciled. Unmatch in Bank Reconciliation first.");
        }

        for (ReceiptAllocation alloc : receipt.getAllocations()) {
            Invoice invoice = invoiceRepository.findByCompanyIdAndId(companyId, alloc.getInvoiceId()).orElse(null);
            if (invoice != null) {
                BigDecimal restoredDue = invoice.getBalanceDue().add(alloc.getAmount()).setScale(2, RoundingMode.HALF_UP);
                BigDecimal restoredPaid = invoice.getAmountPaid().subtract(alloc.getAmount()).setScale(2, RoundingMode.HALF_UP);
                invoice.setBalanceDue(restoredDue);
                invoice.setAmountPaid(restoredPaid);

                if (restoredDue.compareTo(invoice.getTotal()) == 0) {
                    boolean pastDue = invoice.getDueDate() != null && invoice.getDueDate().isBefore(LocalDate.now());
                    invoice.setStatus(pastDue ? InvoiceStatus.OVERDUE : InvoiceStatus.SENT);
                } else {
                    invoice.setStatus(InvoiceStatus.PARTIAL);
                }

                invoiceRepository.save(invoice);
            }
        }

        if (receipt.getJournalEntryId() != null) {
            postingService.reverseJournalEntry(receipt.getJournalEntryId(),
                    "Voiding Receipt " + receipt.getReceiptNo() + (reason != null ? ": " + reason : ""));
        }

        receipt.setStatus(ReceiptStatus.VOID);
        receipt.setUnappliedAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));

        Receipt saved = receiptRepository.save(receipt);
        Customer customer = customerRepository.findByCompanyIdAndId(companyId, receipt.getCustomerId()).orElse(null);
        BankAccount bankAccount = bankAccountRepository.findByCompanyIdAndId(companyId, receipt.getBankAccountId()).orElse(null);
        return mapToDto(saved, customer, bankAccount);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('RECEIPT_VIEW')")
    public ReceiptDto getReceiptById(Long id) {
        Long companyId = CurrentUser.getCompanyId();
        Receipt receipt = receiptRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("RECEIPT_NOT_FOUND", "Receipt not found with id: " + id));

        Customer customer = customerRepository.findByCompanyIdAndId(companyId, receipt.getCustomerId()).orElse(null);
        BankAccount bankAccount = bankAccountRepository.findByCompanyIdAndId(companyId, receipt.getBankAccountId()).orElse(null);
        return mapToDto(receipt, customer, bankAccount);
    }

    @Override
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('RECEIPT_VIEW')")
    public PageResponse<ReceiptDto> getReceipts(Long customerId, Pageable pageable) {
        Long companyId = CurrentUser.getCompanyId();
        Page<Receipt> page;
        if (customerId != null) {
            page = receiptRepository.findByCompanyIdAndCustomerId(companyId, customerId, pageable);
        } else {
            page = receiptRepository.findByCompanyId(companyId, pageable);
        }

        return PageResponse.from(page.map(r -> {
            Customer cust = customerRepository.findByCompanyIdAndId(companyId, r.getCustomerId()).orElse(null);
            BankAccount bank = bankAccountRepository.findByCompanyIdAndId(companyId, r.getBankAccountId()).orElse(null);
            return mapToDto(r, cust, bank);
        }));
    }

    private ReceiptDto mapToDto(Receipt receipt, Customer customer, BankAccount bankAccount) {
        ReceiptDto dto = salesMapper.toReceiptDto(receipt);
        String custName = customer != null ? customer.getName() : null;
        String custCode = customer != null ? customer.getCode() : null;
        String bankName = bankAccount != null ? bankAccount.getName() : null;

        List<ReceiptAllocationDto> allocationDtos = new ArrayList<>();
        for (ReceiptAllocation alloc : receipt.getAllocations()) {
            Invoice inv = invoiceRepository.findByCompanyIdAndId(receipt.getCompanyId(), alloc.getInvoiceId()).orElse(null);
            String invNo = inv != null ? inv.getInvoiceNo() : null;
            allocationDtos.add(new ReceiptAllocationDto(alloc.getId(), alloc.getInvoiceId(), invNo, alloc.getAmount()));
        }

        return new ReceiptDto(
                dto.id(),
                dto.companyId(),
                dto.receiptNo(),
                dto.customerId(),
                custName,
                custCode,
                dto.receiptDate(),
                dto.bankAccountId(),
                bankName,
                dto.paymentMethod(),
                dto.reference(),
                dto.currencyCode(),
                dto.amount(),
                dto.unappliedAmount(),
                dto.status(),
                dto.journalEntryId(),
                allocationDtos,
                receipt.getExchangeRate() != null ? receipt.getExchangeRate() : BigDecimal.ONE
        );
    }

    private BigDecimal resolveExchangeRate(Long companyId, String currency, String baseCurrency,
                                             java.time.LocalDate txnDate, BigDecimal requestedRate) {
        if (requestedRate != null && requestedRate.compareTo(BigDecimal.ZERO) > 0) {
            return requestedRate.setScale(6, RoundingMode.HALF_UP);
        }
        if (currency == null || baseCurrency == null || currency.equalsIgnoreCase(baseCurrency)) {
            return BigDecimal.ONE.setScale(6, RoundingMode.HALF_UP);
        }
        if (exchangeRateRepository != null) {
            return exchangeRateRepository
                    .findFirstByCompanyIdAndFromCurrencyAndToCurrencyAndRateDateLessThanEqualOrderByRateDateDesc(
                            companyId, currency, baseCurrency, txnDate)
                    .map(ExchangeRate::getRate)
                    .map(r -> r.setScale(6, RoundingMode.HALF_UP))
                    .orElse(BigDecimal.ONE.setScale(6, RoundingMode.HALF_UP));
        }
        return BigDecimal.ONE.setScale(6, RoundingMode.HALF_UP);
    }

    private Long resolveFxAccountId(Long companyId, boolean gain) {
        if (accountRepository == null) {
            throw new BusinessException("FX_ACCOUNT_NOT_FOUND", "Account repository unavailable to resolve FX gain/loss account");
        }
        String preferredCode = gain ? "4900" : "6200";
        Optional<Account> byCode = accountRepository.findByCompanyIdAndCode(companyId, preferredCode);
        if (byCode.isPresent() && !Boolean.TRUE.equals(byCode.get().getIsGroup()) && Boolean.TRUE.equals(byCode.get().getIsActive())) {
            return byCode.get().getId();
        }
        AccountType targetType = gain ? AccountType.INCOME : AccountType.EXPENSE;
        List<Account> companyAccounts = accountRepository.findByCompanyIdOrderByCodeAsc(companyId);
        return companyAccounts.stream()
                .filter(a -> a.getAccountType() == targetType && !Boolean.TRUE.equals(a.getIsGroup()) && Boolean.TRUE.equals(a.getIsActive()))
                .filter(a -> {
                    String n = a.getName() != null ? a.getName().toLowerCase() : "";
                    return n.contains("foreign exchange") || n.contains("fx");
                })
                .map(Account::getId)
                .findFirst()
                .orElseGet(() -> companyAccounts.stream()
                        .filter(a -> a.getAccountType() == targetType && !Boolean.TRUE.equals(a.getIsGroup()) && Boolean.TRUE.equals(a.getIsActive()))
                        .map(Account::getId)
                        .findFirst()
                        .orElseThrow(() -> new BusinessException("FX_ACCOUNT_NOT_FOUND",
                                "No active " + (gain ? "FX Gain (INCOME)" : "FX Loss (EXPENSE)") + " account found for company: " + companyId)));
    }
}

