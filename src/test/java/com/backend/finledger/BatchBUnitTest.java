package com.backend.finledger;

import com.backend.finledger.attachment.repository.AttachmentRepository;
import com.backend.finledger.banking.entity.*;
import com.backend.finledger.banking.repository.BankAccountRepository;
import com.backend.finledger.banking.repository.BankReconciliationRepository;
import com.backend.finledger.banking.repository.BankStatementLineRepository;
import com.backend.finledger.banking.repository.BankStatementRepository;
import com.backend.finledger.banking.dto.ReconciliationMatchRequest;
import com.backend.finledger.banking.service.impl.BankReconciliationServiceImpl;
import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.DocType;
import com.backend.finledger.common.ForbiddenException;
import com.backend.finledger.common.NumberSeriesService;
import com.backend.finledger.common.mail.MailService;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.crm.repository.CrmPipelineStageRepository;
import com.backend.finledger.crm.repository.OpportunityRepository;
import com.backend.finledger.currency.entity.ExchangeRate;
import com.backend.finledger.currency.repository.ExchangeRateRepository;
import com.backend.finledger.expense.dto.BatchReimburseRequest;
import com.backend.finledger.expense.dto.BatchReimburseResponse;
import com.backend.finledger.expense.dto.CreateExpenseRequest;
import com.backend.finledger.expense.dto.ExpenseDto;
import com.backend.finledger.expense.dto.ExpenseLineRequest;
import com.backend.finledger.expense.entity.*;
import com.backend.finledger.expense.repository.ExpenseApprovalRepository;
import com.backend.finledger.expense.repository.ExpenseCategoryRepository;
import com.backend.finledger.expense.repository.ExpenseLineRepository;
import com.backend.finledger.expense.repository.ExpenseRepository;
import com.backend.finledger.expense.service.ApprovalPolicy;
import com.backend.finledger.expense.service.impl.ExpenseServiceImpl;
import com.backend.finledger.expense.service.impl.ReimbursementServiceImpl;
import com.backend.finledger.inventory.entity.*;
import com.backend.finledger.inventory.repository.*;
import com.backend.finledger.inventory.service.StockService;
import com.backend.finledger.inventory.service.impl.CostingServiceImpl;
import com.backend.finledger.ledger.dto.JournalEntryDto;
import com.backend.finledger.ledger.dto.SourceDocumentPostingRequest;
import com.backend.finledger.ledger.entity.Account;
import com.backend.finledger.ledger.entity.JournalLine;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.ledger.repository.JournalEntryRepository;
import com.backend.finledger.ledger.repository.JournalLineRepository;
import com.backend.finledger.ledger.service.PostingService;
import com.backend.finledger.purchases.dto.*;
import com.backend.finledger.purchases.entity.*;
import com.backend.finledger.purchases.mapper.PurchasesMapper;
import com.backend.finledger.purchases.repository.BillRepository;
import com.backend.finledger.purchases.repository.PaymentRepository;
import com.backend.finledger.purchases.repository.VendorRepository;
import com.backend.finledger.purchases.service.ApAgeingService;
import com.backend.finledger.purchases.service.impl.ApAgeingServiceImpl;
import com.backend.finledger.purchases.service.impl.BillServiceImpl;
import com.backend.finledger.purchases.service.impl.PaymentServiceImpl;
import com.backend.finledger.report.dto.ExpenseAnalysisReportDto;
import com.backend.finledger.report.dto.VatReturnReportDto;
import com.backend.finledger.report.service.impl.ReportServiceImpl;
import com.backend.finledger.sales.dto.*;
import com.backend.finledger.sales.entity.*;
import com.backend.finledger.sales.mapper.SalesMapper;
import com.backend.finledger.sales.repository.CustomerRepository;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.sales.repository.ReceiptRepository;
import com.backend.finledger.sales.service.ArAgeingService;
import com.backend.finledger.sales.service.impl.ArAgeingServiceImpl;
import com.backend.finledger.sales.service.impl.InvoiceServiceImpl;
import com.backend.finledger.sales.service.impl.ReceiptServiceImpl;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.tax.entity.TaxRate;
import com.backend.finledger.tax.entity.TaxType;
import com.backend.finledger.tax.repository.TaxRateRepository;
import com.backend.finledger.tax.service.TaxCalculator;
import com.backend.finledger.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BatchBUnitTest {

    private MockedStatic<CurrentUser> currentUserMock;

    @BeforeEach
    void setUp() {
        currentUserMock = Mockito.mockStatic(CurrentUser.class);
        currentUserMock.when(CurrentUser::getCompanyId).thenReturn(1L);
        currentUserMock.when(CurrentUser::getUserId).thenReturn(10L);
    }

    @AfterEach
    void tearDown() {
        currentUserMock.close();
    }

    @Test
    @DisplayName("1. Invoice, Bill, and Expense auto-resolve exchangeRate from ExchangeRateRepository")
    void testDefaultFxRateLookup() {
        Company company = new Company();
        company.setId(1L);
        company.setBaseCurrency("AED");

        CompanyRepository compRepo = mock(CompanyRepository.class);
        when(compRepo.findById(1L)).thenReturn(Optional.of(company));

        ExchangeRateRepository fxRepo = mock(ExchangeRateRepository.class);
        ExchangeRate usdRate = new ExchangeRate(1L, "USD", "AED", LocalDate.of(2026, 5, 1), new BigDecimal("3.672500"));
        when(fxRepo.findFirstByCompanyIdAndFromCurrencyAndToCurrencyAndRateDateLessThanEqualOrderByRateDateDesc(
                eq(1L), eq("USD"), eq("AED"), any(LocalDate.class)))
                .thenReturn(Optional.of(usdRate));

        // 1a. InvoiceServiceImpl
        InvoiceRepository invRepo = mock(InvoiceRepository.class);
        CustomerRepository custRepo = mock(CustomerRepository.class);
        TaxRateRepository trRepo = mock(TaxRateRepository.class);
        AccountRepository accRepo = mock(AccountRepository.class);
        PostingService postingService = mock(PostingService.class);
        NumberSeriesService nsService = mock(NumberSeriesService.class);
        SalesMapper salesMapper = mock(SalesMapper.class);
        Customer cust = new Customer();
        cust.setId(5L);
        cust.setCurrencyCode("USD");
        when(custRepo.findByCompanyIdAndId(1L, 5L)).thenReturn(Optional.of(cust));
        Account revAcc = new Account();
        revAcc.setId(401L);
        when(accRepo.findByCompanyIdAndId(1L, 401L)).thenReturn(Optional.of(revAcc));
        when(invRepo.save(any(Invoice.class))).thenAnswer(inv -> {
            Invoice saved = inv.getArgument(0);
            assertEquals(0, new BigDecimal("3.672500").compareTo(saved.getExchangeRate()));
            return saved;
        });
        when(salesMapper.toInvoiceDto(any())).thenReturn(mock(InvoiceDto.class));

        InvoiceServiceImpl invService = new InvoiceServiceImpl(
                invRepo, custRepo, trRepo, accRepo, compRepo, postingService, nsService,
                new TaxCalculator(), salesMapper, mock(ItemRepository.class),
                mock(WarehouseRepository.class), mock(StockService.class), mock(MailService.class));
        ReflectionTestUtils.setField(invService, "exchangeRateRepository", fxRepo);

        invService.createInvoice(new InvoiceRequest(
                InvoiceDocType.INVOICE, 5L, LocalDate.of(2026, 5, 10), null, "USD", null,
                null, null, null,
                List.of(new InvoiceLineRequest((short) 1, null, "Svc", BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ZERO, null, 401L, null, null)),
                false));

        // 1b. Missing FX rate throws EXCHANGE_RATE_NOT_FOUND
        when(fxRepo.findFirstByCompanyIdAndFromCurrencyAndToCurrencyAndRateDateLessThanEqualOrderByRateDateDesc(
                eq(1L), eq("EUR"), eq("AED"), any(LocalDate.class)))
                .thenReturn(Optional.empty());
        BusinessException missingEx = assertThrows(BusinessException.class, () -> invService.createInvoice(new InvoiceRequest(
                InvoiceDocType.INVOICE, 5L, LocalDate.of(2026, 5, 10), null, "EUR", null,
                null, null, null,
                List.of(new InvoiceLineRequest((short) 1, null, "Svc", BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ZERO, null, 401L, null, null)),
                false)));
        assertEquals("EXCHANGE_RATE_NOT_FOUND", missingEx.getCode());

        // 1c. BillServiceImpl
        BillRepository billRepo = mock(BillRepository.class);
        VendorRepository vendRepo = mock(VendorRepository.class);
        PurchasesMapper purMapper = mock(PurchasesMapper.class);
        Vendor vendor = new Vendor();
        vendor.setId(6L);
        vendor.setCurrencyCode("USD");
        when(vendRepo.findByCompanyIdAndId(1L, 6L)).thenReturn(Optional.of(vendor));
        when(billRepo.save(any(Bill.class))).thenAnswer(inv -> {
            Bill saved = inv.getArgument(0);
            assertEquals(0, new BigDecimal("3.672500").compareTo(saved.getExchangeRate()));
            return saved;
        });
        when(purMapper.toBillDto(any())).thenReturn(mock(BillDto.class));

        BillServiceImpl billService = new BillServiceImpl(
                billRepo, vendRepo, trRepo, accRepo, compRepo, postingService, nsService,
                new TaxCalculator(), purMapper, mock(ItemRepository.class),
                mock(WarehouseRepository.class), mock(StockService.class));
        ReflectionTestUtils.setField(billService, "exchangeRateRepository", fxRepo);

        billService.createBill(new BillRequest(
                BillDocType.BILL, null, 6L, LocalDate.of(2026, 5, 10), null, "USD", null, null,
                List.of(new BillLineRequest((short) 1, null, 401L, null, "Purchase", BigDecimal.ONE, BigDecimal.TEN, null, null))));

        // 1d. ExpenseServiceImpl
        ExpenseRepository expRepo = mock(ExpenseRepository.class);
        ExpenseCategoryRepository catRepo = mock(ExpenseCategoryRepository.class);
        ExpenseCategory cat = new ExpenseCategory();
        cat.setId(1L);
        cat.setAccountId(401L);
        when(catRepo.findByCompanyIdAndId(1L, 1L)).thenReturn(Optional.of(cat));
        when(nsService.generateNextNumber(1L, DocType.EXPENSE)).thenReturn("EXP-001");
        when(expRepo.save(any(Expense.class))).thenAnswer(inv -> {
            Expense saved = inv.getArgument(0);
            assertEquals(0, new BigDecimal("3.672500").compareTo(saved.getExchangeRate()));
            return saved;
        });

        ExpenseServiceImpl expService = new ExpenseServiceImpl(
                expRepo, mock(ExpenseLineRepository.class), mock(ExpenseApprovalRepository.class),
                catRepo, accRepo, trRepo, mock(BankAccountRepository.class), compRepo,
                mock(UserRepository.class), vendRepo, mock(JournalEntryRepository.class),
                postingService, nsService, mock(ApprovalPolicy.class), mock(AttachmentRepository.class));
        ReflectionTestUtils.setField(expService, "exchangeRateRepository", fxRepo);

        expService.createExpense(new CreateExpenseRequest(
                LocalDate.of(2026, 5, 10), PaidBy.EMPLOYEE, 10L, null, null, null, "USD", null,
                List.of(new ExpenseLineRequest((short) 1, 1L, null, "Travel", BigDecimal.TEN, null, null, null, false))));
    }

    @Test
    @DisplayName("2. Receipt and Payment reject mismatched currency or CREDIT_NOTE / DEBIT_NOTE allocation")
    void testReceiptAndPaymentCurrencyAndDocTypeGuards() {
        Company company = new Company();
        company.setId(1L);
        company.setBaseCurrency("AED");
        CompanyRepository compRepo = mock(CompanyRepository.class);
        when(compRepo.findById(1L)).thenReturn(Optional.of(company));

        BankAccount bank = new BankAccount();
        bank.setId(1L);
        bank.setGlAccountId(1110L);
        BankAccountRepository baRepo = mock(BankAccountRepository.class);
        when(baRepo.findByCompanyIdAndId(1L, 1L)).thenReturn(Optional.of(bank));

        // Receipt guards
        Customer cust = new Customer();
        cust.setId(5L);
        cust.setName("Acme");
        cust.setCurrencyCode("AED");
        CustomerRepository custRepo = mock(CustomerRepository.class);
        when(custRepo.findByCompanyIdAndId(1L, 5L)).thenReturn(Optional.of(cust));

        Invoice cn = new Invoice();
        cn.setId(101L);
        cn.setInvoiceNo("CN-001");
        cn.setCustomerId(5L);
        cn.setDocType(InvoiceDocType.CREDIT_NOTE);
        cn.setStatus(InvoiceStatus.SENT);
        cn.setCurrencyCode("AED");
        cn.setBalanceDue(new BigDecimal("100.00"));

        Invoice usdInv = new Invoice();
        usdInv.setId(102L);
        usdInv.setInvoiceNo("INV-USD");
        usdInv.setCustomerId(5L);
        usdInv.setDocType(InvoiceDocType.INVOICE);
        usdInv.setStatus(InvoiceStatus.SENT);
        usdInv.setCurrencyCode("USD");
        usdInv.setBalanceDue(new BigDecimal("100.00"));

        InvoiceRepository invRepo = mock(InvoiceRepository.class);
        when(invRepo.findByCompanyIdAndId(1L, 101L)).thenReturn(Optional.of(cn));
        when(invRepo.findByCompanyIdAndId(1L, 102L)).thenReturn(Optional.of(usdInv));

        ReceiptServiceImpl receiptService = new ReceiptServiceImpl(
                mock(ReceiptRepository.class), custRepo, invRepo, baRepo, compRepo,
                mock(PostingService.class), mock(NumberSeriesService.class), mock(SalesMapper.class));

        BusinessException cnEx = assertThrows(BusinessException.class, () -> receiptService.createReceipt(
                new ReceiptRequest(5L, LocalDate.now(), 1L, PaymentMethod.BANK_TRANSFER, null, "AED",
                        new BigDecimal("50.00"), List.of(new ReceiptAllocationRequest(101L, new BigDecimal("50.00"))))));
        assertEquals("INVALID_DOCUMENT_TYPE", cnEx.getCode());

        BusinessException ccyEx = assertThrows(BusinessException.class, () -> receiptService.createReceipt(
                new ReceiptRequest(5L, LocalDate.now(), 1L, PaymentMethod.BANK_TRANSFER, null, "AED",
                        new BigDecimal("50.00"), List.of(new ReceiptAllocationRequest(102L, new BigDecimal("50.00"))))));
        assertEquals("CURRENCY_MISMATCH", ccyEx.getCode());

        // Payment guards
        Vendor vend = new Vendor();
        vend.setId(6L);
        vend.setName("Supplier");
        vend.setCurrencyCode("AED");
        VendorRepository vendRepo = mock(VendorRepository.class);
        when(vendRepo.findByCompanyIdAndId(1L, 6L)).thenReturn(Optional.of(vend));

        Bill dn = new Bill();
        dn.setId(201L);
        dn.setBillNo("DN-001");
        dn.setVendorId(6L);
        dn.setDocType(BillDocType.DEBIT_NOTE);
        dn.setStatus(BillStatus.APPROVED);
        dn.setCurrencyCode("AED");
        dn.setBalanceDue(new BigDecimal("100.00"));

        Bill usdBill = new Bill();
        usdBill.setId(202L);
        usdBill.setBillNo("BILL-USD");
        usdBill.setVendorId(6L);
        usdBill.setDocType(BillDocType.BILL);
        usdBill.setStatus(BillStatus.APPROVED);
        usdBill.setCurrencyCode("USD");
        usdBill.setBalanceDue(new BigDecimal("100.00"));

        BillRepository billRepo = mock(BillRepository.class);
        when(billRepo.findByCompanyIdAndId(1L, 201L)).thenReturn(Optional.of(dn));
        when(billRepo.findByCompanyIdAndId(1L, 202L)).thenReturn(Optional.of(usdBill));

        PaymentServiceImpl paymentService = new PaymentServiceImpl(
                mock(PaymentRepository.class), vendRepo, billRepo, baRepo, compRepo,
                mock(PostingService.class), mock(NumberSeriesService.class), mock(PurchasesMapper.class));

        BusinessException dnEx = assertThrows(BusinessException.class, () -> paymentService.createPayment(
                new PaymentRequest(6L, LocalDate.now(), 1L, PaymentMethod.BANK_TRANSFER, null, "AED",
                        new BigDecimal("50.00"), List.of(new PaymentAllocationRequest(201L, new BigDecimal("50.00"))))));
        assertEquals("INVALID_DOCUMENT_TYPE", dnEx.getCode());

        BusinessException billCcyEx = assertThrows(BusinessException.class, () -> paymentService.createPayment(
                new PaymentRequest(6L, LocalDate.now(), 1L, PaymentMethod.BANK_TRANSFER, null, "AED",
                        new BigDecimal("50.00"), List.of(new PaymentAllocationRequest(202L, new BigDecimal("50.00"))))));
        assertEquals("CURRENCY_MISMATCH", billCcyEx.getCode());
    }

    @Test
    @DisplayName("3. Batch reimbursement converts foreign-currency expenses to base currency")
    void testBatchReimbursementFxConversion() {
        Company company = new Company();
        company.setId(1L);
        company.setBaseCurrency("AED");
        CompanyRepository compRepo = mock(CompanyRepository.class);
        when(compRepo.findById(1L)).thenReturn(Optional.of(company));

        BankAccount bank = new BankAccount();
        bank.setId(1L);
        bank.setName("Main Bank");
        bank.setGlAccountId(1110L);
        BankAccountRepository baRepo = mock(BankAccountRepository.class);
        when(baRepo.findByCompanyIdAndId(1L, 1L)).thenReturn(Optional.of(bank));

        Account payAcc = new Account();
        payAcc.setId(2150L);
        AccountRepository accRepo = mock(AccountRepository.class);
        when(accRepo.findByCompanyIdAndCode(1L, "2150")).thenReturn(Optional.of(payAcc));

        Expense exp = new Expense();
        exp.setId(10L);
        exp.setExpenseNo("EXP-FX-1");
        exp.setPaidBy(PaidBy.EMPLOYEE);
        exp.setStatus(ExpenseStatus.POSTED);
        exp.setCurrencyCode("USD");
        exp.setExchangeRate(new BigDecimal("3.672500"));
        exp.setTotal(new BigDecimal("100.00")); // Base = 367.25 AED

        ExpenseRepository expRepo = mock(ExpenseRepository.class);
        when(expRepo.findByCompanyIdAndIdIn(1L, List.of(10L))).thenReturn(List.of(exp));
        when(expRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PostingService postingService = mock(PostingService.class);
        ArgumentCaptor<SourceDocumentPostingRequest> postCaptor = ArgumentCaptor.forClass(SourceDocumentPostingRequest.class);
        when(postingService.postDocument(postCaptor.capture()))
                .thenReturn(new JournalEntryDto(99L, 1L, "JV-99", LocalDate.now(), null, null, null, null, null, "AED", BigDecimal.ONE, new BigDecimal("367.25"), new BigDecimal("367.25"), null, null, null, null, null));

        ReimbursementServiceImpl reimbService = new ReimbursementServiceImpl(
                expRepo, baRepo, accRepo, compRepo, postingService);

        BatchReimburseResponse resp = reimbService.reimburseExpenses(new BatchReimburseRequest(List.of(10L), 1L, LocalDate.now()));
        assertEquals(0, new BigDecimal("367.25").compareTo(resp.totalAmount()));
        assertEquals(0, new BigDecimal("367.25").compareTo(postCaptor.getValue().lines().get(0).debit()));
    }

    @Test
    @DisplayName("4. AR & AP Ageing convert foreign-currency balanceDue and exclude CREDIT_NOTE / DEBIT_NOTE")
    void testAgeingFxConversionAndNoteExclusion() {
        Invoice invUsd = new Invoice();
        invUsd.setId(1L);
        invUsd.setCustomerId(5L);
        invUsd.setDocType(InvoiceDocType.INVOICE);
        invUsd.setDueDate(LocalDate.of(2026, 5, 1));
        invUsd.setCurrencyCode("USD");
        invUsd.setExchangeRate(new BigDecimal("3.670000"));
        invUsd.setBalanceDue(new BigDecimal("100.00")); // 367.00 AED

        Invoice cn = new Invoice();
        cn.setId(2L);
        cn.setCustomerId(5L);
        cn.setDocType(InvoiceDocType.CREDIT_NOTE);
        cn.setDueDate(LocalDate.of(2026, 5, 1));
        cn.setBalanceDue(new BigDecimal("50.00"));

        InvoiceRepository invRepo = mock(InvoiceRepository.class);
        when(invRepo.findByCompanyIdAndStatusInAndBalanceDueGreaterThan(eq(1L), any(), eq(BigDecimal.ZERO)))
                .thenReturn(List.of(invUsd, cn));
        CustomerRepository custRepo = mock(CustomerRepository.class);
        when(custRepo.findByCompanyIdAndId(1L, 5L)).thenReturn(Optional.empty());

        ArAgeingServiceImpl arService = new ArAgeingServiceImpl(invRepo, custRepo);
        ArAgeingReportDto ar = arService.getArAgeingReport(LocalDate.of(2026, 5, 1));
        assertEquals(0, new BigDecimal("367.00").compareTo(ar.grandTotal()));

        Bill billUsd = new Bill();
        billUsd.setId(1L);
        billUsd.setVendorId(6L);
        billUsd.setDocType(BillDocType.BILL);
        billUsd.setDueDate(LocalDate.of(2026, 5, 1));
        billUsd.setCurrencyCode("USD");
        billUsd.setExchangeRate(new BigDecimal("3.670000"));
        billUsd.setBalanceDue(new BigDecimal("200.00")); // 734.00 AED

        Bill dn = new Bill();
        dn.setId(2L);
        dn.setVendorId(6L);
        dn.setDocType(BillDocType.DEBIT_NOTE);
        dn.setDueDate(LocalDate.of(2026, 5, 1));
        dn.setBalanceDue(new BigDecimal("40.00"));

        BillRepository billRepo = mock(BillRepository.class);
        when(billRepo.findByCompanyIdAndStatusInAndBalanceDueGreaterThan(eq(1L), any(), eq(BigDecimal.ZERO)))
                .thenReturn(List.of(billUsd, dn));
        VendorRepository vendRepo = mock(VendorRepository.class);
        when(vendRepo.findByCompanyIdAndId(1L, 6L)).thenReturn(Optional.empty());

        ApAgeingServiceImpl apService = new ApAgeingServiceImpl(billRepo, vendRepo);
        ApAgeingReportDto ap = apService.getApAgeingReport(LocalDate.of(2026, 5, 1));
        assertEquals(0, new BigDecimal("734.00").compareTo(ap.grandTotal()));
    }

    @Test
    @DisplayName("5. VAT 201 uses post-discount net amounts, populates exemptSalesAmount, and converts FX")
    void testVatReturnPostDiscountAndExempt() {
        TaxRate stdRate = new TaxRate();
        stdRate.setId(1L);
        stdRate.setTaxType(TaxType.STANDARD);
        TaxRate exemptRate = new TaxRate();
        exemptRate.setId(2L);
        exemptRate.setTaxType(TaxType.EXEMPT);

        TaxRateRepository trRepo = mock(TaxRateRepository.class);
        when(trRepo.findByCompanyId(1L)).thenReturn(List.of(stdRate, exemptRate));

        Invoice inv = new Invoice();
        inv.setDocType(InvoiceDocType.INVOICE);
        inv.setExchangeRate(new BigDecimal("2.000000"));
        // Gross subtotal would be 1000, but lineTotal after 10% discount is 900.00
        inv.setSubtotal(new BigDecimal("1000.00"));
        inv.setDiscountTotal(new BigDecimal("100.00"));

        InvoiceLine l1 = new InvoiceLine();
        l1.setTaxRateId(1L);
        // lineTotal is VAT-inclusive in FinLedger (900.00 net + 45.00 VAT = 945.00)
        l1.setLineTotal(new BigDecimal("945.00"));
        l1.setTaxAmount(new BigDecimal("45.00"));  // * 2 = 90.00
        InvoiceLine l2 = new InvoiceLine();
        l2.setTaxRateId(2L);
        l2.setLineTotal(new BigDecimal("250.00")); // * 2 = 500.00 exempt
        l2.setTaxAmount(BigDecimal.ZERO);
        inv.setLines(List.of(l1, l2));

        InvoiceRepository invRepo = mock(InvoiceRepository.class);
        when(invRepo.findPostedInvoicesBetween(eq(1L), any(), any())).thenReturn(List.of(inv));
        BillRepository billRepo = mock(BillRepository.class);
        when(billRepo.findPostedBillsBetween(eq(1L), any(), any())).thenReturn(Collections.emptyList());
        ExpenseRepository expRepo = mock(ExpenseRepository.class);
        when(expRepo.findByCompanyIdAndExpenseDateBetween(eq(1L), any(), any()))
                .thenReturn(Collections.emptyList());

        ReportServiceImpl reportService = new ReportServiceImpl(
                mock(AccountRepository.class), mock(JournalLineRepository.class), mock(JournalEntryRepository.class),
                mock(BankAccountRepository.class), mock(OpportunityRepository.class), mock(CrmPipelineStageRepository.class),
                mock(StockBalanceRepository.class), mock(StockMovementRepository.class), mock(ItemRepository.class),
                mock(ItemCategoryRepository.class), mock(WarehouseRepository.class), expRepo,
                mock(ExpenseCategoryRepository.class), mock(ArAgeingService.class), mock(ApAgeingService.class),
                invRepo, billRepo);
        ReflectionTestUtils.setField(reportService, "taxRateRepository", trRepo);

        VatReturnReportDto vat = reportService.getVatReturnReport(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));
        assertEquals(0, new BigDecimal("1800.00").compareTo(vat.standardRatedSalesAmount()));
        assertEquals(0, new BigDecimal("90.00").compareTo(vat.standardRatedSalesVat()));
        assertEquals(0, new BigDecimal("500.00").compareTo(vat.exemptSalesAmount()));
    }

    @Test
    @DisplayName("6. Voiding OVERDUE bill reverses GL & stock; FIFO includes SALE_RETURN")
    void testOverdueBillVoidAndFifoSaleReturn() {
        // 6a. Overdue bill void
        Bill bill = new Bill();
        bill.setId(50L);
        bill.setCompanyId(1L);
        bill.setDocType(BillDocType.BILL);
        bill.setStatus(BillStatus.OVERDUE);
        bill.setAmountPaid(BigDecimal.ZERO);
        bill.setJournalEntryId(500L);
        BillLine bl = new BillLine();
        bl.setId(51L);
        bl.setItemId(10L);
        bl.setWarehouseId(1L);
        bl.setQuantity(new BigDecimal("5"));
        bill.addLine(bl);

        BillRepository billRepo = mock(BillRepository.class);
        when(billRepo.findByCompanyIdAndId(1L, 50L)).thenReturn(Optional.of(bill));
        when(billRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        PostingService postingService = mock(PostingService.class);
        StockService stockService = mock(StockService.class);
        Item item = new Item();
        item.setId(10L);
        item.setItemType(ItemType.INVENTORY);
        ItemRepository itemRepo = mock(ItemRepository.class);
        when(itemRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(item));
        VendorRepository vendRepo = mock(VendorRepository.class);
        when(vendRepo.findByCompanyIdAndId(eq(1L), any())).thenReturn(Optional.empty());
        PurchasesMapper purMapper = mock(PurchasesMapper.class);
        when(purMapper.toBillDto(any())).thenReturn(mock(BillDto.class));

        BillServiceImpl billService = new BillServiceImpl(
                billRepo, vendRepo, mock(TaxRateRepository.class), mock(AccountRepository.class),
                mock(CompanyRepository.class), postingService, mock(NumberSeriesService.class),
                new TaxCalculator(), purMapper, itemRepo, mock(WarehouseRepository.class), stockService);

        billService.voidBill(50L, "Vendor cancelled");
        verify(postingService, times(1)).reverseJournalEntry(eq(500L), anyString());
        verify(stockService, times(1)).issueStock(
                eq(1L), eq(10L), eq(1L), eq(new BigDecimal("5")),
                eq(MovementType.PURCHASE_RETURN), eq(StockSourceType.BILL), eq(50L), eq(51L),
                isNull(), eq(BigDecimal.ZERO), eq(java.time.LocalDate.now()));

        // 6b. FIFO includes SALE_RETURN
        StockMovement m1 = new StockMovement();
        m1.setMovementType(MovementType.PURCHASE);
        m1.setQuantity(new BigDecimal("10"));
        m1.setUnitCost(new BigDecimal("100.00"));
        StockMovement m2 = new StockMovement();
        m2.setMovementType(MovementType.SALE);
        m2.setQuantity(new BigDecimal("-10"));
        m2.setUnitCost(new BigDecimal("100.00"));
        StockMovement m3 = new StockMovement();
        m3.setMovementType(MovementType.SALE_RETURN);
        m3.setQuantity(new BigDecimal("5"));
        m3.setUnitCost(new BigDecimal("120.00"));

        StockMovementRepository smRepo = mock(StockMovementRepository.class);
        when(smRepo.findMovementsByItemAndWarehouse(1L, 10L, 1L)).thenReturn(List.of(m1, m2, m3));
        CostingServiceImpl costing = new CostingServiceImpl(mock(StockBalanceRepository.class), itemRepo, smRepo);
        BigDecimal fifoCost = costing.calculateIssueUnitCost(1L, 10L, 1L, new BigDecimal("5"));
        assertEquals(0, new BigDecimal("120.0000").compareTo(fifoCost));
    }

    @Test
    @DisplayName("7. 2-step expense approval segregation & Expense Analysis filtering")
    void testExpenseApprovalSegregationAndAnalysisFiltering() {
        Expense exp = new Expense();
        exp.setId(70L);
        exp.setCompanyId(1L);
        exp.setStatus(ExpenseStatus.SUBMITTED);
        exp.setPaidBy(PaidBy.EMPLOYEE);
        exp.setEmployeeUserId(1L);
        exp.setTotal(new BigDecimal("5000.00"));

        ExpenseRepository expRepo = mock(ExpenseRepository.class);
        when(expRepo.findByCompanyIdAndId(1L, 70L)).thenReturn(Optional.of(exp));
        ApprovalPolicy policy = mock(ApprovalPolicy.class);
        when(policy.getRequiredApprovalSteps(exp)).thenReturn(2);
        when(policy.isFinanceStep(exp, 2)).thenReturn(true);

        ExpenseApproval step1 = new ExpenseApproval(70L, 1, 10L, "Manager", ApprovalDecision.APPROVED, "OK");
        ExpenseApprovalRepository apprRepo = mock(ExpenseApprovalRepository.class);
        when(apprRepo.findByExpenseIdOrderByStepAsc(70L)).thenReturn(List.of(step1));

        ExpenseServiceImpl expService = new ExpenseServiceImpl(
                expRepo, mock(ExpenseLineRepository.class), apprRepo,
                mock(ExpenseCategoryRepository.class), mock(AccountRepository.class), mock(TaxRateRepository.class),
                mock(BankAccountRepository.class), mock(CompanyRepository.class), mock(UserRepository.class),
                mock(VendorRepository.class), mock(JournalEntryRepository.class), mock(PostingService.class),
                mock(NumberSeriesService.class), policy, mock(AttachmentRepository.class));

        // Same user (10L) attempting Step 2 -> blocked
        ForbiddenException dupApprover = assertThrows(ForbiddenException.class,
                () -> expService.approveExpense(70L, "Step 2"));
        assertEquals("DUPLICATE_APPROVER_NOT_ALLOWED", dupApprover.getCode());

        // Different user (20L) without EXPENSE_REIMBURSE / SETTINGS_EDIT -> blocked
        currentUserMock.when(CurrentUser::getUserId).thenReturn(20L);
        currentUserMock.when(() -> CurrentUser.hasAnyAuthority("EXPENSE_REIMBURSE", "SETTINGS_EDIT")).thenReturn(false);
        ForbiddenException noFin = assertThrows(ForbiddenException.class,
                () -> expService.approveExpense(70L, "Step 2"));
        assertEquals("FINANCE_APPROVAL_REQUIRED", noFin.getCode());

        // Expense Analysis excludes DRAFT, REJECTED, VOID
        Expense draft = new Expense(); draft.setId(1L); draft.setStatus(ExpenseStatus.DRAFT); draft.setTotal(new BigDecimal("999"));
        Expense rejected = new Expense(); rejected.setId(2L); rejected.setStatus(ExpenseStatus.REJECTED); rejected.setTotal(new BigDecimal("888"));
        Expense voided = new Expense(); voided.setId(3L); voided.setStatus(ExpenseStatus.VOID); voided.setTotal(new BigDecimal("777"));
        Expense posted = new Expense(); posted.setId(4L); posted.setStatus(ExpenseStatus.POSTED); posted.setTotal(new BigDecimal("100.00"));
        when(expRepo.searchExpenses(eq(1L), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(draft, rejected, voided, posted)));

        ReportServiceImpl reportService = new ReportServiceImpl(
                mock(AccountRepository.class), mock(JournalLineRepository.class), mock(JournalEntryRepository.class),
                mock(BankAccountRepository.class), mock(OpportunityRepository.class), mock(CrmPipelineStageRepository.class),
                mock(StockBalanceRepository.class), mock(StockMovementRepository.class), mock(ItemRepository.class),
                mock(ItemCategoryRepository.class), mock(WarehouseRepository.class), expRepo,
                mock(ExpenseCategoryRepository.class), mock(ArAgeingService.class), mock(ApAgeingService.class),
                mock(InvoiceRepository.class), mock(BillRepository.class));

        ExpenseAnalysisReportDto analysis = reportService.getExpenseAnalysisReport(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), "category");
        assertEquals(0, new BigDecimal("100.00").compareTo(analysis.grandTotal()));
    }

    @Test
    @DisplayName("8. Bank reconciliation blocks matching reconciled lines & unmatching completed reconciliations")
    void testBankReconciliationGuards() {
        BankAccount ba = new BankAccount();
        ba.setId(1L);
        ba.setGlAccountId(1110L);

        BankReconciliation inProgress = new BankReconciliation();
        inProgress.setId(10L);
        inProgress.setBankAccountId(1L);
        inProgress.setStatus(ReconciliationStatus.IN_PROGRESS);

        BankReconciliation completed = new BankReconciliation();
        completed.setId(9L);
        completed.setBankAccountId(1L);
        completed.setStatementDate(LocalDate.of(2026, 5, 31));
        completed.setStatus(ReconciliationStatus.COMPLETED);

        BankStatement stmt = new BankStatement();
        stmt.setId(1L);
        stmt.setBankAccountId(1L);

        BankStatementLine stmtLine = new BankStatementLine();
        stmtLine.setId(55L);
        stmtLine.setBankStatement(stmt);
        stmtLine.setTxnDate(LocalDate.of(2026, 5, 15));
        stmtLine.setMatchStatus(MatchStatus.UNMATCHED);

        JournalLine alreadyReconciledJl = new JournalLine();
        alreadyReconciledJl.setId(77L);
        alreadyReconciledJl.setAccountId(1110L);
        alreadyReconciledJl.setIsReconciled(true);

        BankAccountRepository baRepo = mock(BankAccountRepository.class);
        when(baRepo.findByCompanyIdAndId(1L, 1L)).thenReturn(Optional.of(ba));
        BankReconciliationRepository reconRepo = mock(BankReconciliationRepository.class);
        when(reconRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(inProgress));
        BankStatementLineRepository bslRepo = mock(BankStatementLineRepository.class);
        when(bslRepo.findByCompanyIdAndId(1L, 55L)).thenReturn(Optional.of(stmtLine));
        JournalLineRepository jlRepo = mock(JournalLineRepository.class);
        when(jlRepo.findByCompanyIdAndId(1L, 77L)).thenReturn(Optional.of(alreadyReconciledJl));

        BankReconciliationServiceImpl reconService = new BankReconciliationServiceImpl(
                reconRepo, baRepo, mock(BankStatementRepository.class), bslRepo,
                jlRepo, mock(AccountRepository.class), mock(PostingService.class));

        // 8a. Matching already-reconciled JournalLine throws
        BusinessException dupMatch = assertThrows(BusinessException.class,
                () -> reconService.match(10L, new ReconciliationMatchRequest(55L, 77L)));
        assertEquals("JOURNAL_LINE_ALREADY_RECONCILED", dupMatch.getCode());

        // 8b. Unmatching line covered by a COMPLETED reconciliation throws
        stmtLine.setMatchStatus(MatchStatus.MATCHED);
        stmtLine.setMatchedJournalLineId(77L);
        when(reconRepo.findByCompanyIdAndBankAccountIdOrderByStatementDateDesc(1L, 1L))
                .thenReturn(List.of(inProgress, completed));

        BusinessException lockedUnmatch = assertThrows(BusinessException.class,
                () -> reconService.unmatch(10L, 55L));
        assertEquals("RECONCILIATION_ALREADY_COMPLETED", lockedUnmatch.getCode());
    }
}
