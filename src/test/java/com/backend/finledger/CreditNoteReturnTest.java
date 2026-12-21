package com.backend.finledger;

import com.backend.finledger.banking.entity.BankAccount;
import com.backend.finledger.banking.repository.BankAccountRepository;
import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.DocType;
import com.backend.finledger.common.NumberSeriesService;
import com.backend.finledger.common.mail.MailService;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.inventory.entity.Item;
import com.backend.finledger.inventory.entity.ItemType;
import com.backend.finledger.inventory.entity.MovementType;
import com.backend.finledger.inventory.entity.StockMovement;
import com.backend.finledger.inventory.entity.StockSourceType;
import com.backend.finledger.inventory.repository.ItemRepository;
import com.backend.finledger.inventory.repository.WarehouseRepository;
import com.backend.finledger.inventory.service.StockService;
import com.backend.finledger.ledger.dto.JournalEntryDto;
import com.backend.finledger.ledger.dto.SourceDocumentPostingRequest;
import com.backend.finledger.ledger.entity.Account;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.ledger.service.PostingService;
import com.backend.finledger.sales.dto.ApplyCreditNoteRequest;
import com.backend.finledger.sales.dto.InvoiceDto;
import com.backend.finledger.sales.dto.InvoiceLineRequest;
import com.backend.finledger.sales.dto.InvoiceRequest;
import com.backend.finledger.sales.dto.RefundCreditNoteRequest;
import com.backend.finledger.sales.dto.ReturnableInvoiceLineDto;
import com.backend.finledger.sales.entity.CreditNoteApplication;
import com.backend.finledger.sales.entity.CreditNoteRefund;
import com.backend.finledger.sales.entity.Customer;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceDocType;
import com.backend.finledger.sales.entity.InvoiceLine;
import com.backend.finledger.sales.entity.InvoiceStatus;
import com.backend.finledger.sales.entity.PaymentMethod;
import com.backend.finledger.sales.entity.ZatcaInvoiceType;
import com.backend.finledger.sales.mapper.SalesMapper;
import com.backend.finledger.sales.repository.CreditNoteApplicationRepository;
import com.backend.finledger.sales.repository.CreditNoteRefundRepository;
import com.backend.finledger.sales.repository.CustomerRepository;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.sales.service.impl.InvoiceServiceImpl;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.tax.entity.TaxRate;
import com.backend.finledger.tax.entity.TaxType;
import com.backend.finledger.tax.repository.TaxRateRepository;
import com.backend.finledger.tax.service.TaxCalculator;
import com.backend.finledger.zatca.repository.ZatcaConfigRepository;
import com.backend.finledger.zatca.service.ZatcaInvoiceSubmissionService;
import com.backend.finledger.zatca.xml.ZatcaUblXmlBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CreditNoteReturnTest {

    @Mock private InvoiceRepository invoiceRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private TaxRateRepository taxRateRepository;
    @Mock private AccountRepository accountRepository;
    @Mock private CompanyRepository companyRepository;
    @Mock private PostingService postingService;
    @Mock private NumberSeriesService numberSeriesService;
    @Mock private SalesMapper salesMapper;
    @Mock private ItemRepository itemRepository;
    @Mock private WarehouseRepository warehouseRepository;
    @Mock private StockService stockService;
    @Mock private MailService mailService;
    @Mock private ZatcaConfigRepository zatcaConfigRepository;
    @Mock private BankAccountRepository bankAccountRepository;
    @Mock private CreditNoteRefundRepository creditNoteRefundRepository;
    @Mock private CreditNoteApplicationRepository creditNoteApplicationRepository;

    private MockedStatic<CurrentUser> mockedCurrentUser;
    private InvoiceServiceImpl invoiceService;
    private TaxCalculator taxCalculator = new TaxCalculator();
    private final Long companyId = 1L;

    private Company company;
    private Customer customer;
    private Account revAccount;
    private Account invAccount;
    private Account cogsAccount;
    private Item item;
    private Invoice originalInvoice;
    private InvoiceLine originalLine;

    @BeforeEach
    void setUp() {
        mockedCurrentUser = Mockito.mockStatic(CurrentUser.class);
        mockedCurrentUser.when(CurrentUser::getCompanyId).thenReturn(companyId);
        mockedCurrentUser.when(CurrentUser::getUserId).thenReturn(10L);
        mockedCurrentUser.when(() -> CurrentUser.hasAuthority(anyString())).thenReturn(true);
        invoiceService = new InvoiceServiceImpl(
                invoiceRepository, customerRepository, taxRateRepository, accountRepository,
                companyRepository, postingService, numberSeriesService, taxCalculator,
                salesMapper, itemRepository, warehouseRepository, stockService, mailService
        );
        invoiceService.setBankAccountRepository(bankAccountRepository);
        invoiceService.setCreditNoteRefundRepository(creditNoteRefundRepository);
        invoiceService.setCreditNoteApplicationRepository(creditNoteApplicationRepository);

        company = new Company();
        company.setId(companyId);
        company.setLegalName("Test Trading LLC");
        company.setTrn("300000000000003");
        company.setCountryCode("SA");
        company.setBaseCurrency("SAR");

        customer = new Customer();
        customer.setId(20L);
        customer.setCompanyId(companyId);
        customer.setCode("CUST-01");
        customer.setName("Walk-In Customer");
        customer.setArAccountId(100L);
        customer.setCurrencyCode("SAR");
        customer.setPaymentTermsDays((short) 30);

        revAccount = new Account();
        revAccount.setId(400L);
        revAccount.setCode("4000");
        revAccount.setIsActive(true);
        revAccount.setIsGroup(false);

        invAccount = new Account();
        invAccount.setId(130L);
        invAccount.setCode("1300");

        cogsAccount = new Account();
        cogsAccount.setId(500L);
        cogsAccount.setCode("5100");

        item = new Item();
        item.setId(50L);
        item.setCompanyId(companyId);
        item.setSku("SKU-001");
        item.setName("Widget");
        item.setItemType(ItemType.INVENTORY);
        item.setInventoryAccountId(invAccount.getId());
        item.setCogsAccountId(cogsAccount.getId());
        item.setPurchasePrice(new BigDecimal("40.00"));

        originalInvoice = new Invoice();
        originalInvoice.setId(1000L);
        originalInvoice.setCompanyId(companyId);
        originalInvoice.setInvoiceNo("INV-00012");
        originalInvoice.setDocType(InvoiceDocType.INVOICE);
        originalInvoice.setZatcaInvoiceType(ZatcaInvoiceType.SIMPLIFIED);
        originalInvoice.setStatus(InvoiceStatus.SENT);
        originalInvoice.setCustomerId(customer.getId());
        originalInvoice.setCurrencyCode("SAR");
        originalInvoice.setExchangeRate(BigDecimal.ONE.setScale(6));

        originalLine = new InvoiceLine();
        originalLine.setId(2000L);
        originalLine.setLineNo((short) 1);
        originalLine.setItemId(item.getId());
        originalLine.setDescription("Widget");
        originalLine.setQuantity(new BigDecimal("10"));
        originalLine.setUnitPrice(new BigDecimal("100.00"));
        originalLine.setDiscountPct(BigDecimal.ZERO);
        originalLine.setAccountId(revAccount.getId());
        originalLine.setWarehouseId(7L);
        originalLine.setUnitCost(new BigDecimal("45.00"));
        originalInvoice.addLine(originalLine);
    }

    @AfterEach
    void tearDown() {
        if (mockedCurrentUser != null) {
            mockedCurrentUser.close();
        }
    }

    @Test
    void getReturnableLinesComputesRemainingQty() {
        when(invoiceRepository.findByCompanyIdAndId(companyId, 1000L)).thenReturn(Optional.of(originalInvoice));
        when(invoiceRepository.sumCreditedQuantitiesByOriginalLine(companyId, 1000L, null))
                .thenReturn(List.<Object[]>of(new Object[]{2000L, new BigDecimal("3")}));

        List<ReturnableInvoiceLineDto> lines = invoiceService.getReturnableLines(1000L);
        assertEquals(1, lines.size());
        assertEquals(0, new BigDecimal("10").compareTo(lines.get(0).originalQty()));
        assertEquals(0, new BigDecimal("3").compareTo(lines.get(0).creditedQty()));
        assertEquals(0, new BigDecimal("7").compareTo(lines.get(0).remainingQty()));
    }

    @Test
    void createCreditNoteRejectsOverReturn() {
        when(customerRepository.findByCompanyIdAndId(companyId, 20L)).thenReturn(Optional.of(customer));
        when(companyRepository.findById(companyId)).thenReturn(Optional.of(company));
        when(invoiceRepository.findByCompanyIdAndId(companyId, 1000L)).thenReturn(Optional.of(originalInvoice));
        when(invoiceRepository.sumCreditedQuantitiesByOriginalLine(companyId, 1000L, null))
                .thenReturn(List.<Object[]>of(new Object[]{2000L, new BigDecimal("8")}));

        InvoiceRequest req = new InvoiceRequest(
                InvoiceDocType.CREDIT_NOTE,
                20L,
                LocalDate.now(),
                LocalDate.now(),
                "SAR",
                BigDecimal.ONE,
                "Partial return",
                null,
                null,
                List.of(new InvoiceLineRequest(
                        (short) 1, 50L, "Widget", new BigDecimal("3"), new BigDecimal("100.00"),
                        BigDecimal.ZERO, null, 400L, 7L, null, 2000L
                )),
                false,
                ZatcaInvoiceType.SIMPLIFIED,
                1000L,
                "Customer returned 3 units",
                true
        );

        BusinessException ex = assertThrows(BusinessException.class, () -> invoiceService.createInvoice(req));
        assertEquals("CREDIT_QTY_EXCEEDS_SOLD", ex.getCode());
    }

    @Test
    void sendCreditNoteWithRestockReceivesStockAndReversesCogs() {
        Invoice cn = new Invoice();
        cn.setId(3000L);
        cn.setCompanyId(companyId);
        cn.setInvoiceNo("DRAFT-CN1");
        cn.setDocType(InvoiceDocType.CREDIT_NOTE);
        cn.setStatus(InvoiceStatus.DRAFT);
        cn.setCustomerId(20L);
        cn.setInvoiceDate(LocalDate.now());
        cn.setDueDate(LocalDate.now());
        cn.setCurrencyCode("SAR");
        cn.setExchangeRate(BigDecimal.ONE.setScale(6));
        cn.setTotal(new BigDecimal("300.00"));
        cn.setOriginalInvoiceId(1000L);
        cn.setOriginalInvoiceNo("INV-00012");
        cn.setReturnReason("Returned 3 units");
        cn.setRestockInventory(true);

        InvoiceLine cnLine = new InvoiceLine();
        cnLine.setId(4000L);
        cnLine.setItemId(50L);
        cnLine.setDescription("Widget");
        cnLine.setQuantity(new BigDecimal("3"));
        cnLine.setUnitPrice(new BigDecimal("100.00"));
        cnLine.setTaxAmount(BigDecimal.ZERO);
        cnLine.setLineTotal(new BigDecimal("300.00"));
        cnLine.setAccountId(400L);
        cnLine.setWarehouseId(7L);
        cnLine.setUnitCost(new BigDecimal("45.00"));
        cnLine.setOriginalInvoiceLineId(2000L);
        cn.addLine(cnLine);

        when(invoiceRepository.findByCompanyIdAndId(companyId, 3000L)).thenReturn(Optional.of(cn));
        when(invoiceRepository.findByCompanyIdAndId(companyId, 1000L)).thenReturn(Optional.of(originalInvoice));
        when(invoiceRepository.sumCreditedQuantitiesByOriginalLine(companyId, 1000L, 3000L)).thenReturn(List.of());
        when(customerRepository.findByCompanyIdAndId(companyId, 20L)).thenReturn(Optional.of(customer));
        when(numberSeriesService.generateNextNumber(companyId, DocType.CREDIT_NOTE)).thenReturn("CN-00001");
        when(itemRepository.findByCompanyIdAndId(companyId, 50L)).thenReturn(Optional.of(item));
        when(stockService.receiveStock(eq(companyId), eq(50L), eq(7L), eq(new BigDecimal("3")),
                eq(new BigDecimal("45.00")), eq(MovementType.SALE_RETURN), eq(StockSourceType.INVOICE),
                eq(3000L), eq(4000L), isNull(), any())).thenReturn(new StockMovement());
        JournalEntryDto jeDto = mock(JournalEntryDto.class);
        when(jeDto.id()).thenReturn(999L);
        when(postingService.postDocument(any())).thenReturn(jeDto);
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(inv -> inv.getArgument(0));
        when(salesMapper.toInvoiceDto(any())).thenReturn(mock(InvoiceDto.class));
        when(salesMapper.toInvoiceLineDtoList(any())).thenReturn(List.of());

        invoiceService.sendInvoice(3000L);

        verify(stockService, times(1)).receiveStock(
                eq(companyId), eq(50L), eq(7L), eq(new BigDecimal("3")), eq(new BigDecimal("45.00")),
                eq(MovementType.SALE_RETURN), eq(StockSourceType.INVOICE), eq(3000L), eq(4000L), isNull(), any());

        ArgumentCaptor<SourceDocumentPostingRequest> captor = ArgumentCaptor.forClass(SourceDocumentPostingRequest.class);
        verify(postingService).postDocument(captor.capture());
        // 4 lines: DR Sales 300, DR Inventory 135, CR COGS 135, CR AR 300
        assertEquals(4, captor.getValue().lines().size());
        assertTrue(captor.getValue().lines().stream().anyMatch(l ->
                l.accountId().equals(invAccount.getId()) && l.debit().compareTo(new BigDecimal("135.00")) == 0));
        assertTrue(captor.getValue().lines().stream().anyMatch(l ->
                l.accountId().equals(cogsAccount.getId()) && l.credit().compareTo(new BigDecimal("135.00")) == 0));
    }

    @Test
    void zatcaXmlEmitsOriginalInvoiceNoAndReturnReason() {
        ZatcaUblXmlBuilder builder = new ZatcaUblXmlBuilder();
        Invoice cn = new Invoice();
        cn.setInvoiceNo("CN-00001");
        cn.setDocType(InvoiceDocType.CREDIT_NOTE);
        cn.setZatcaInvoiceType(ZatcaInvoiceType.SIMPLIFIED);
        cn.setZatcaUuid("11111111-1111-1111-1111-111111111111");
        cn.setInvoiceDate(LocalDate.of(2026, 12, 15));
        cn.setCurrencyCode("SAR");
        cn.setOriginalInvoiceNo("INV-00012");
        cn.setReturnReason("Partial sales return - 3 units");
        cn.setSubtotal(new BigDecimal("300.00"));
        cn.setTaxTotal(new BigDecimal("45.00"));
        cn.setTotal(new BigDecimal("345.00"));

        TaxRate tr = new TaxRate();
        tr.setId(1L);
        tr.setTaxType(TaxType.STANDARD);
        tr.setRate(new BigDecimal("15.00"));

        InvoiceLine line = new InvoiceLine();
        line.setLineNo((short) 1);
        line.setDescription("Widget");
        line.setQuantity(new BigDecimal("3"));
        line.setUnitPrice(new BigDecimal("100.00"));
        line.setTaxRateId(1L);
        line.setTaxAmount(new BigDecimal("45.00"));
        line.setLineTotal(new BigDecimal("345.00"));
        cn.addLine(line);

        String xml = builder.buildInvoiceXml(cn, company, customer, Map.of(1L, tr), 2L, "PREVHASH==");
        assertTrue(xml.contains("<cbc:InvoiceTypeCode name=\"0200000\">381</cbc:InvoiceTypeCode>"));
        assertTrue(xml.contains("<cac:BillingReference>"));
        assertTrue(xml.contains("<cbc:ID>INV-00012</cbc:ID>"));
        assertTrue(xml.contains("<cbc:InstructionNote>Partial sales return - 3 units</cbc:InstructionNote>"));
    }

    @Test
    void zatcaSubmissionBlocksCreditNoteWithoutOriginalInvoiceNo() {
        Invoice cn = new Invoice();
        cn.setId(5000L);
        cn.setCompanyId(companyId);
        cn.setInvoiceNo("CN-00099");
        cn.setDocType(InvoiceDocType.CREDIT_NOTE);
        cn.setStatus(InvoiceStatus.SENT);
        InvoiceLine line = new InvoiceLine();
        line.setDescription("Widget");
        cn.addLine(line);

        when(invoiceRepository.findByCompanyIdAndId(companyId, 5000L)).thenReturn(Optional.of(cn));

        ZatcaInvoiceSubmissionService service = new ZatcaInvoiceSubmissionService(
                invoiceRepository, customerRepository, companyRepository, taxRateRepository,
                zatcaConfigRepository, null, null, null, null, null, null
        );

        BusinessException ex = assertThrows(BusinessException.class, () -> service.submitInvoice(companyId, 5000L));
        assertEquals("ZATCA_BILLING_REF_REQUIRED", ex.getCode());
    }

    @Test
    void fullRefundPostsDrArCrBankAndMarksCreditNotePaid() {
        Invoice cn = new Invoice();
        cn.setId(6000L);
        cn.setCompanyId(companyId);
        cn.setInvoiceNo("CN-00010");
        cn.setDocType(InvoiceDocType.CREDIT_NOTE);
        cn.setStatus(InvoiceStatus.SENT);
        cn.setCustomerId(20L);
        cn.setCurrencyCode("SAR");
        cn.setExchangeRate(BigDecimal.ONE.setScale(6));
        cn.setTotal(new BigDecimal("345.00"));
        cn.setAmountPaid(BigDecimal.ZERO.setScale(2));
        cn.setBalanceDue(new BigDecimal("345.00"));

        BankAccount bank = new BankAccount();
        bank.setId(9L);
        bank.setCompanyId(companyId);
        bank.setName("Main Bank");
        bank.setGlAccountId(1010L);
        bank.setIsActive(true);

        when(invoiceRepository.findByCompanyIdAndId(companyId, 6000L)).thenReturn(Optional.of(cn));
        when(bankAccountRepository.findByCompanyIdAndId(companyId, 9L)).thenReturn(Optional.of(bank));
        when(customerRepository.findByCompanyIdAndId(companyId, 20L)).thenReturn(Optional.of(customer));
        JournalEntryDto jeDto = mock(JournalEntryDto.class);
        when(jeDto.id()).thenReturn(777L);
        when(postingService.postDocument(any())).thenReturn(jeDto);
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(inv -> inv.getArgument(0));
        when(salesMapper.toInvoiceDto(any())).thenReturn(mock(InvoiceDto.class));
        when(salesMapper.toInvoiceLineDtoList(any())).thenReturn(List.of());

        RefundCreditNoteRequest req = new RefundCreditNoteRequest(
                9L, LocalDate.of(2026, 12, 15), new BigDecimal("345.00"),
                PaymentMethod.BANK_TRANSFER, "TXN-1", "Full cash refund"
        );
        invoiceService.refundCreditNote(6000L, req);

        assertEquals(InvoiceStatus.PAID, cn.getStatus());
        assertEquals(0, new BigDecimal("345.00").compareTo(cn.getAmountPaid()));
        assertEquals(0, BigDecimal.ZERO.compareTo(cn.getBalanceDue()));
        verify(creditNoteRefundRepository, times(1)).save(any(CreditNoteRefund.class));

        ArgumentCaptor<SourceDocumentPostingRequest> captor = ArgumentCaptor.forClass(SourceDocumentPostingRequest.class);
        verify(postingService).postDocument(captor.capture());
        assertTrue(captor.getValue().lines().stream().anyMatch(l ->
                l.accountId().equals(customer.getArAccountId()) && l.debit().compareTo(new BigDecimal("345.00")) == 0));
        assertTrue(captor.getValue().lines().stream().anyMatch(l ->
                l.accountId().equals(1010L) && l.credit().compareTo(new BigDecimal("345.00")) == 0));
    }

    @Test
    void partialRefundSetsStatusPartialAndUpdatesBalanceDue() {
        Invoice cn = new Invoice();
        cn.setId(6001L);
        cn.setCompanyId(companyId);
        cn.setInvoiceNo("CN-00011");
        cn.setDocType(InvoiceDocType.CREDIT_NOTE);
        cn.setStatus(InvoiceStatus.SENT);
        cn.setCustomerId(20L);
        cn.setCurrencyCode("SAR");
        cn.setExchangeRate(BigDecimal.ONE.setScale(6));
        cn.setTotal(new BigDecimal("345.00"));
        cn.setAmountPaid(BigDecimal.ZERO.setScale(2));
        cn.setBalanceDue(new BigDecimal("345.00"));

        BankAccount cash = new BankAccount();
        cash.setId(10L);
        cash.setCompanyId(companyId);
        cash.setName("Cash Box");
        cash.setGlAccountId(1001L);
        cash.setIsActive(true);

        when(invoiceRepository.findByCompanyIdAndId(companyId, 6001L)).thenReturn(Optional.of(cn));
        when(bankAccountRepository.findByCompanyIdAndId(companyId, 10L)).thenReturn(Optional.of(cash));
        when(customerRepository.findByCompanyIdAndId(companyId, 20L)).thenReturn(Optional.of(customer));
        JournalEntryDto jeDto = mock(JournalEntryDto.class);
        when(jeDto.id()).thenReturn(778L);
        when(postingService.postDocument(any())).thenReturn(jeDto);
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(inv -> inv.getArgument(0));
        when(salesMapper.toInvoiceDto(any())).thenReturn(mock(InvoiceDto.class));
        when(salesMapper.toInvoiceLineDtoList(any())).thenReturn(List.of());

        invoiceService.refundCreditNote(6001L, new RefundCreditNoteRequest(
                10L, LocalDate.of(2026, 12, 15), new BigDecimal("200.00"),
                PaymentMethod.CASH, null, "Partial cash refund"
        ));

        assertEquals(InvoiceStatus.PARTIAL, cn.getStatus());
        assertEquals(0, new BigDecimal("200.00").compareTo(cn.getAmountPaid()));
        assertEquals(0, new BigDecimal("145.00").compareTo(cn.getBalanceDue()));
    }

    @Test
    void overRefundThrowsRefundExceedsBalance() {
        Invoice cn = new Invoice();
        cn.setId(6002L);
        cn.setCompanyId(companyId);
        cn.setInvoiceNo("CN-00012");
        cn.setDocType(InvoiceDocType.CREDIT_NOTE);
        cn.setStatus(InvoiceStatus.PARTIAL);
        cn.setTotal(new BigDecimal("345.00"));
        cn.setAmountPaid(new BigDecimal("200.00"));
        cn.setBalanceDue(new BigDecimal("145.00"));

        when(invoiceRepository.findByCompanyIdAndId(companyId, 6002L)).thenReturn(Optional.of(cn));

        BusinessException ex = assertThrows(BusinessException.class, () ->
                invoiceService.refundCreditNote(6002L, new RefundCreditNoteRequest(
                        9L, LocalDate.of(2026, 12, 15), new BigDecimal("200.00"),
                        PaymentMethod.BANK_TRANSFER, null, null
                )));
        assertEquals("REFUND_EXCEEDS_BALANCE", ex.getCode());
    }

    @Test
    void refundOnRegularInvoiceThrowsNotACreditNote() {
        when(invoiceRepository.findByCompanyIdAndId(companyId, 1000L)).thenReturn(Optional.of(originalInvoice));

        BusinessException ex = assertThrows(BusinessException.class, () ->
                invoiceService.refundCreditNote(1000L, new RefundCreditNoteRequest(
                        9L, LocalDate.of(2026, 12, 15), new BigDecimal("100.00"),
                        PaymentMethod.BANK_TRANSFER, null, null
                )));
        assertEquals("NOT_A_CREDIT_NOTE", ex.getCode());
    }

    @Test
    void partialApplyCreditNoteToInvoiceUpdatesBothBalances() {
        Invoice cn = new Invoice();
        cn.setId(7000L);
        cn.setCompanyId(companyId);
        cn.setInvoiceNo("CN-00020");
        cn.setDocType(InvoiceDocType.CREDIT_NOTE);
        cn.setStatus(InvoiceStatus.SENT);
        cn.setCustomerId(20L);
        cn.setCurrencyCode("SAR");
        cn.setTotal(new BigDecimal("345.00"));
        cn.setAmountPaid(BigDecimal.ZERO.setScale(2));
        cn.setBalanceDue(new BigDecimal("345.00"));

        Invoice inv = new Invoice();
        inv.setId(7001L);
        inv.setCompanyId(companyId);
        inv.setInvoiceNo("INV-00020");
        inv.setDocType(InvoiceDocType.INVOICE);
        inv.setStatus(InvoiceStatus.SENT);
        inv.setCustomerId(20L);
        inv.setCurrencyCode("SAR");
        inv.setTotal(new BigDecimal("1150.00"));
        inv.setAmountPaid(BigDecimal.ZERO.setScale(2));
        inv.setBalanceDue(new BigDecimal("1150.00"));

        when(invoiceRepository.findByCompanyIdAndId(companyId, 7000L)).thenReturn(Optional.of(cn));
        when(invoiceRepository.findByCompanyIdAndId(companyId, 7001L)).thenReturn(Optional.of(inv));
        when(customerRepository.findByCompanyIdAndId(companyId, 20L)).thenReturn(Optional.of(customer));
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
        when(salesMapper.toInvoiceDto(any())).thenReturn(mock(InvoiceDto.class));
        when(salesMapper.toInvoiceLineDtoList(any())).thenReturn(List.of());

        invoiceService.applyCreditNote(7000L, new ApplyCreditNoteRequest(
                7001L, LocalDate.of(2026, 12, 16), new BigDecimal("200.00"), "Partial credit apply"
        ));

        assertEquals(InvoiceStatus.PARTIAL, cn.getStatus());
        assertEquals(0, new BigDecimal("200.00").compareTo(cn.getAmountPaid()));
        assertEquals(0, new BigDecimal("145.00").compareTo(cn.getBalanceDue()));

        assertEquals(InvoiceStatus.PARTIAL, inv.getStatus());
        assertEquals(0, new BigDecimal("200.00").compareTo(inv.getAmountPaid()));
        assertEquals(0, new BigDecimal("950.00").compareTo(inv.getBalanceDue()));
        verify(creditNoteApplicationRepository, times(1)).save(any(CreditNoteApplication.class));
    }

    @Test
    void overApplyCreditNoteRejectsExceedingInvoiceOrCreditBalance() {
        Invoice cn = new Invoice();
        cn.setId(7002L);
        cn.setCompanyId(companyId);
        cn.setDocType(InvoiceDocType.CREDIT_NOTE);
        cn.setStatus(InvoiceStatus.SENT);
        cn.setCustomerId(20L);
        cn.setCurrencyCode("SAR");
        cn.setBalanceDue(new BigDecimal("500.00"));

        Invoice inv = new Invoice();
        inv.setId(7003L);
        inv.setCompanyId(companyId);
        inv.setInvoiceNo("INV-00021");
        inv.setDocType(InvoiceDocType.INVOICE);
        inv.setStatus(InvoiceStatus.SENT);
        inv.setCustomerId(20L);
        inv.setCurrencyCode("SAR");
        inv.setBalanceDue(new BigDecimal("300.00"));

        when(invoiceRepository.findByCompanyIdAndId(companyId, 7002L)).thenReturn(Optional.of(cn));
        when(invoiceRepository.findByCompanyIdAndId(companyId, 7003L)).thenReturn(Optional.of(inv));

        BusinessException ex = assertThrows(BusinessException.class, () ->
                invoiceService.applyCreditNote(7002L, new ApplyCreditNoteRequest(
                        7003L, LocalDate.of(2026, 12, 16), new BigDecimal("400.00"), null
                )));
        assertEquals("APPLICATION_EXCEEDS_INVOICE_BALANCE", ex.getCode());
    }

    @Test
    void unapplyCreditNoteRestoresBothBalances() {
        Invoice cn = new Invoice();
        cn.setId(7010L);
        cn.setCompanyId(companyId);
        cn.setDocType(InvoiceDocType.CREDIT_NOTE);
        cn.setStatus(InvoiceStatus.PAID);
        cn.setCustomerId(20L);
        cn.setTotal(new BigDecimal("345.00"));
        cn.setAmountPaid(new BigDecimal("345.00"));
        cn.setBalanceDue(BigDecimal.ZERO.setScale(2));

        Invoice inv = new Invoice();
        inv.setId(7011L);
        inv.setCompanyId(companyId);
        inv.setDocType(InvoiceDocType.INVOICE);
        inv.setStatus(InvoiceStatus.PARTIAL);
        inv.setCustomerId(20L);
        inv.setDueDate(LocalDate.now().plusDays(10));
        inv.setTotal(new BigDecimal("1150.00"));
        inv.setAmountPaid(new BigDecimal("345.00"));
        inv.setBalanceDue(new BigDecimal("805.00"));

        CreditNoteApplication app = new CreditNoteApplication();
        app.setId(90L);
        app.setCompanyId(companyId);
        app.setCreditNoteId(7010L);
        app.setInvoiceId(7011L);
        app.setAmount(new BigDecimal("345.00"));

        when(creditNoteApplicationRepository.findByCompanyIdAndId(companyId, 90L)).thenReturn(Optional.of(app));
        when(invoiceRepository.findByCompanyIdAndId(companyId, 7010L)).thenReturn(Optional.of(cn));
        when(invoiceRepository.findByCompanyIdAndId(companyId, 7011L)).thenReturn(Optional.of(inv));
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(i -> i.getArgument(0));
        when(customerRepository.findByCompanyIdAndId(companyId, 20L)).thenReturn(Optional.of(customer));
        when(salesMapper.toInvoiceDto(any())).thenReturn(mock(InvoiceDto.class));
        when(salesMapper.toInvoiceLineDtoList(any())).thenReturn(List.of());

        invoiceService.unapplyCreditNote(7010L, 90L);

        assertEquals(InvoiceStatus.SENT, cn.getStatus());
        assertEquals(0, new BigDecimal("345.00").compareTo(cn.getBalanceDue()));
        assertEquals(InvoiceStatus.SENT, inv.getStatus());
        assertEquals(0, new BigDecimal("1150.00").compareTo(inv.getBalanceDue()));
        verify(creditNoteApplicationRepository, times(1)).delete(app);
    }
}
