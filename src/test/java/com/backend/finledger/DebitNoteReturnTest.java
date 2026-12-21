package com.backend.finledger;

import com.backend.finledger.banking.entity.BankAccount;
import com.backend.finledger.banking.repository.BankAccountRepository;
import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.DocType;
import com.backend.finledger.common.NumberSeriesService;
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
import com.backend.finledger.purchases.dto.ApplyDebitNoteRequest;
import com.backend.finledger.purchases.dto.BillDto;
import com.backend.finledger.purchases.dto.BillLineRequest;
import com.backend.finledger.purchases.dto.BillRequest;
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
import com.backend.finledger.purchases.service.impl.BillServiceImpl;
import com.backend.finledger.sales.entity.PaymentMethod;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.tax.repository.TaxRateRepository;
import com.backend.finledger.tax.service.TaxCalculator;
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
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DebitNoteReturnTest {

    @Mock private BillRepository billRepository;
    @Mock private VendorRepository vendorRepository;
    @Mock private TaxRateRepository taxRateRepository;
    @Mock private AccountRepository accountRepository;
    @Mock private CompanyRepository companyRepository;
    @Mock private PostingService postingService;
    @Mock private NumberSeriesService numberSeriesService;
    @Mock private PurchasesMapper purchasesMapper;
    @Mock private ItemRepository itemRepository;
    @Mock private WarehouseRepository warehouseRepository;
    @Mock private StockService stockService;
    @Mock private BankAccountRepository bankAccountRepository;
    @Mock private DebitNoteRefundRepository debitNoteRefundRepository;
    @Mock private DebitNoteApplicationRepository debitNoteApplicationRepository;

    private MockedStatic<CurrentUser> mockedCurrentUser;
    private BillServiceImpl billService;
    private final Long companyId = 1L;

    private Company company;
    private Vendor vendor;
    private Account invAccount;
    private Item item;
    private Bill originalBill;
    private BillLine originalLine;

    @BeforeEach
    void setUp() {
        mockedCurrentUser = Mockito.mockStatic(CurrentUser.class);
        mockedCurrentUser.when(CurrentUser::getCompanyId).thenReturn(companyId);
        mockedCurrentUser.when(CurrentUser::getUserId).thenReturn(10L);
        mockedCurrentUser.when(() -> CurrentUser.hasAuthority(anyString())).thenReturn(true);

        billService = new BillServiceImpl(
                billRepository, vendorRepository, taxRateRepository, accountRepository,
                companyRepository, postingService, numberSeriesService, new TaxCalculator(),
                purchasesMapper, itemRepository, warehouseRepository, stockService
        );
        billService.setBankAccountRepository(bankAccountRepository);
        billService.setDebitNoteRefundRepository(debitNoteRefundRepository);
        billService.setDebitNoteApplicationRepository(debitNoteApplicationRepository);

        company = new Company();
        company.setId(companyId);
        company.setBaseCurrency("SAR");

        vendor = new Vendor();
        vendor.setId(30L);
        vendor.setCompanyId(companyId);
        vendor.setCode("VEND-01");
        vendor.setName("Acme Supplies");
        vendor.setApAccountId(200L);
        vendor.setCurrencyCode("SAR");
        vendor.setPaymentTermsDays((short) 30);

        invAccount = new Account();
        invAccount.setId(130L);
        invAccount.setCode("1300");
        invAccount.setIsActive(true);
        invAccount.setIsGroup(false);

        item = new Item();
        item.setId(50L);
        item.setCompanyId(companyId);
        item.setSku("SKU-001");
        item.setName("Widget");
        item.setItemType(ItemType.INVENTORY);

        originalBill = new Bill();
        originalBill.setId(1000L);
        originalBill.setCompanyId(companyId);
        originalBill.setBillNo("BILL-00010");
        originalBill.setDocType(BillDocType.BILL);
        originalBill.setStatus(BillStatus.APPROVED);
        originalBill.setVendorId(vendor.getId());
        originalBill.setCurrencyCode("SAR");
        originalBill.setExchangeRate(BigDecimal.ONE.setScale(6));

        originalLine = new BillLine();
        originalLine.setId(2000L);
        originalLine.setLineNo((short) 1);
        originalLine.setItemId(item.getId());
        originalLine.setAccountId(invAccount.getId());
        originalLine.setWarehouseId(7L);
        originalLine.setDescription("Widget");
        originalLine.setQuantity(new BigDecimal("10"));
        originalLine.setUnitPrice(new BigDecimal("50.00"));
        originalBill.addLine(originalLine);
    }

    @AfterEach
    void tearDown() {
        if (mockedCurrentUser != null) {
            mockedCurrentUser.close();
        }
    }

    @Test
    void getReturnableLinesComputesRemainingQty() {
        when(billRepository.findByCompanyIdAndId(companyId, 1000L)).thenReturn(Optional.of(originalBill));
        when(billRepository.sumDebitedQuantitiesByOriginalLine(companyId, 1000L, null))
                .thenReturn(List.<Object[]>of(new Object[]{2000L, new BigDecimal("4")}));

        List<ReturnableBillLineDto> lines = billService.getReturnableLines(1000L);
        assertEquals(1, lines.size());
        assertEquals(0, new BigDecimal("10").compareTo(lines.get(0).originalQty()));
        assertEquals(0, new BigDecimal("4").compareTo(lines.get(0).returnedQty()));
        assertEquals(0, new BigDecimal("6").compareTo(lines.get(0).remainingQty()));
    }

    @Test
    void createDebitNoteRejectsOverReturn() {
        when(vendorRepository.findByCompanyIdAndId(companyId, 30L)).thenReturn(Optional.of(vendor));
        when(companyRepository.findById(companyId)).thenReturn(Optional.of(company));
        when(billRepository.findByCompanyIdAndId(companyId, 1000L)).thenReturn(Optional.of(originalBill));
        when(billRepository.sumDebitedQuantitiesByOriginalLine(companyId, 1000L, null))
                .thenReturn(List.<Object[]>of(new Object[]{2000L, new BigDecimal("8")}));

        BillRequest req = new BillRequest(
                BillDocType.DEBIT_NOTE, null, 30L, LocalDate.now(), LocalDate.now(), "SAR", BigDecimal.ONE,
                "Partial purchase return",
                List.of(new BillLineRequest((short) 1, 50L, 130L, 7L, "Widget", new BigDecimal("3"), new BigDecimal("50.00"), null, null, 2000L)),
                1000L, "Damaged goods returned", true
        );

        BusinessException ex = assertThrows(BusinessException.class, () -> billService.createBill(req));
        assertEquals("DEBIT_QTY_EXCEEDS_PURCHASED", ex.getCode());
    }

    @Test
    void approveDebitNoteWithReturnInventoryIssuesStockAndPostsGl() {
        Bill dn = new Bill();
        dn.setId(3000L);
        dn.setCompanyId(companyId);
        dn.setBillNo("DRAFT-DN1");
        dn.setDocType(BillDocType.DEBIT_NOTE);
        dn.setStatus(BillStatus.DRAFT);
        dn.setVendorId(30L);
        dn.setBillDate(LocalDate.now());
        dn.setDueDate(LocalDate.now());
        dn.setCurrencyCode("SAR");
        dn.setExchangeRate(BigDecimal.ONE.setScale(6));
        dn.setTotal(new BigDecimal("150.00"));
        dn.setOriginalBillId(1000L);
        dn.setOriginalBillNo("BILL-00010");
        dn.setReturnInventory(true);

        BillLine dnLine = new BillLine();
        dnLine.setId(4000L);
        dnLine.setItemId(50L);
        dnLine.setAccountId(130L);
        dnLine.setWarehouseId(7L);
        dnLine.setDescription("Widget");
        dnLine.setQuantity(new BigDecimal("3"));
        dnLine.setUnitPrice(new BigDecimal("50.00"));
        dnLine.setTaxAmount(BigDecimal.ZERO);
        dnLine.setLineTotal(new BigDecimal("150.00"));
        dnLine.setOriginalBillLineId(2000L);
        dn.addLine(dnLine);

        when(billRepository.findByCompanyIdAndId(companyId, 3000L)).thenReturn(Optional.of(dn));
        when(billRepository.findByCompanyIdAndId(companyId, 1000L)).thenReturn(Optional.of(originalBill));
        when(billRepository.sumDebitedQuantitiesByOriginalLine(companyId, 1000L, 3000L)).thenReturn(List.of());
        when(vendorRepository.findByCompanyIdAndId(companyId, 30L)).thenReturn(Optional.of(vendor));
        when(numberSeriesService.generateNextNumber(companyId, DocType.DEBIT_NOTE)).thenReturn("DN-00011");
        when(itemRepository.findByCompanyIdAndId(companyId, 50L)).thenReturn(Optional.of(item));
        when(stockService.issueStock(eq(companyId), eq(50L), eq(7L), eq(new BigDecimal("3")),
                eq(MovementType.PURCHASE_RETURN), eq(StockSourceType.BILL),
                eq(3000L), eq(4000L), isNull(), any(), any())).thenReturn(new StockMovement());
        JournalEntryDto jeDto = mock(JournalEntryDto.class);
        when(jeDto.id()).thenReturn(999L);
        when(postingService.postDocument(any())).thenReturn(jeDto);
        when(billRepository.save(any(Bill.class))).thenAnswer(inv -> inv.getArgument(0));
        when(purchasesMapper.toBillDto(any())).thenReturn(mock(BillDto.class));

        billService.approveBill(3000L);

        verify(stockService, times(1)).issueStock(
                eq(companyId), eq(50L), eq(7L), eq(new BigDecimal("3")),
                eq(MovementType.PURCHASE_RETURN), eq(StockSourceType.BILL), eq(3000L), eq(4000L), isNull(), any(), any());

        ArgumentCaptor<SourceDocumentPostingRequest> captor = ArgumentCaptor.forClass(SourceDocumentPostingRequest.class);
        verify(postingService).postDocument(captor.capture());
        assertTrue(captor.getValue().lines().stream().anyMatch(l ->
                l.accountId().equals(vendor.getApAccountId()) && l.debit().compareTo(new BigDecimal("150.00")) == 0));
        assertTrue(captor.getValue().lines().stream().anyMatch(l ->
                l.accountId().equals(130L) && l.credit().compareTo(new BigDecimal("150.00")) == 0));
    }

    @Test
    void fullVendorRefundPostsDrBankCrApAndMarksDebitNotePaid() {
        Bill dn = new Bill();
        dn.setId(5000L);
        dn.setCompanyId(companyId);
        dn.setBillNo("BILL-00012");
        dn.setDocType(BillDocType.DEBIT_NOTE);
        dn.setStatus(BillStatus.APPROVED);
        dn.setVendorId(30L);
        dn.setCurrencyCode("SAR");
        dn.setExchangeRate(BigDecimal.ONE.setScale(6));
        dn.setTotal(new BigDecimal("150.00"));
        dn.setAmountPaid(BigDecimal.ZERO.setScale(2));
        dn.setBalanceDue(new BigDecimal("150.00"));

        BankAccount bank = new BankAccount();
        bank.setId(9L);
        bank.setCompanyId(companyId);
        bank.setName("Main Bank");
        bank.setGlAccountId(1010L);
        bank.setIsActive(true);

        when(billRepository.findByCompanyIdAndId(companyId, 5000L)).thenReturn(Optional.of(dn));
        when(bankAccountRepository.findByCompanyIdAndId(companyId, 9L)).thenReturn(Optional.of(bank));
        when(vendorRepository.findByCompanyIdAndId(companyId, 30L)).thenReturn(Optional.of(vendor));
        JournalEntryDto jeDto = mock(JournalEntryDto.class);
        when(jeDto.id()).thenReturn(888L);
        when(postingService.postDocument(any())).thenReturn(jeDto);
        when(billRepository.save(any(Bill.class))).thenAnswer(inv -> inv.getArgument(0));
        when(purchasesMapper.toBillDto(any())).thenReturn(mock(BillDto.class));

        billService.refundDebitNote(5000L, new RefundDebitNoteRequest(
                9L, LocalDate.of(2026, 12, 16), new BigDecimal("150.00"),
                PaymentMethod.BANK_TRANSFER, "VREF-1", "Supplier cash refund"
        ));

        assertEquals(BillStatus.PAID, dn.getStatus());
        assertEquals(0, new BigDecimal("150.00").compareTo(dn.getAmountPaid()));
        assertEquals(0, BigDecimal.ZERO.compareTo(dn.getBalanceDue()));
        verify(debitNoteRefundRepository, times(1)).save(any(DebitNoteRefund.class));

        ArgumentCaptor<SourceDocumentPostingRequest> captor = ArgumentCaptor.forClass(SourceDocumentPostingRequest.class);
        verify(postingService).postDocument(captor.capture());
        assertTrue(captor.getValue().lines().stream().anyMatch(l ->
                l.accountId().equals(1010L) && l.debit().compareTo(new BigDecimal("150.00")) == 0));
        assertTrue(captor.getValue().lines().stream().anyMatch(l ->
                l.accountId().equals(vendor.getApAccountId()) && l.credit().compareTo(new BigDecimal("150.00")) == 0));
    }

    @Test
    void overRefundThrowsRefundExceedsBalance() {
        Bill dn = new Bill();
        dn.setId(5001L);
        dn.setCompanyId(companyId);
        dn.setDocType(BillDocType.DEBIT_NOTE);
        dn.setStatus(BillStatus.PARTIAL);
        dn.setTotal(new BigDecimal("150.00"));
        dn.setAmountPaid(new BigDecimal("100.00"));
        dn.setBalanceDue(new BigDecimal("50.00"));

        when(billRepository.findByCompanyIdAndId(companyId, 5001L)).thenReturn(Optional.of(dn));

        BusinessException ex = assertThrows(BusinessException.class, () ->
                billService.refundDebitNote(5001L, new RefundDebitNoteRequest(
                        9L, LocalDate.of(2026, 12, 16), new BigDecimal("80.00"),
                        PaymentMethod.CASH, null, null
                )));
        assertEquals("REFUND_EXCEEDS_BALANCE", ex.getCode());
    }

    @Test
    void refundOnRegularBillThrowsNotADebitNote() {
        when(billRepository.findByCompanyIdAndId(companyId, 1000L)).thenReturn(Optional.of(originalBill));

        BusinessException ex = assertThrows(BusinessException.class, () ->
                billService.refundDebitNote(1000L, new RefundDebitNoteRequest(
                        9L, LocalDate.of(2026, 12, 16), new BigDecimal("50.00"),
                        PaymentMethod.BANK_TRANSFER, null, null
                )));
        assertEquals("NOT_A_DEBIT_NOTE", ex.getCode());
    }

    @Test
    void applyDebitNoteToBillUpdatesBothBalancesAndUnapplyRestores() {
        Bill dn = new Bill();
        dn.setId(8000L);
        dn.setCompanyId(companyId);
        dn.setBillNo("DN-00001");
        dn.setDocType(BillDocType.DEBIT_NOTE);
        dn.setStatus(BillStatus.APPROVED);
        dn.setVendorId(30L);
        dn.setCurrencyCode("SAR");
        dn.setTotal(new BigDecimal("150.00"));
        dn.setAmountPaid(BigDecimal.ZERO.setScale(2));
        dn.setBalanceDue(new BigDecimal("150.00"));

        Bill bill = new Bill();
        bill.setId(8001L);
        bill.setCompanyId(companyId);
        bill.setBillNo("BILL-00020");
        bill.setDocType(BillDocType.BILL);
        bill.setStatus(BillStatus.APPROVED);
        bill.setVendorId(30L);
        bill.setDueDate(LocalDate.now().plusDays(15));
        bill.setCurrencyCode("SAR");
        bill.setTotal(new BigDecimal("500.00"));
        bill.setAmountPaid(BigDecimal.ZERO.setScale(2));
        bill.setBalanceDue(new BigDecimal("500.00"));

        when(billRepository.findByCompanyIdAndId(companyId, 8000L)).thenReturn(Optional.of(dn));
        when(billRepository.findByCompanyIdAndId(companyId, 8001L)).thenReturn(Optional.of(bill));
        when(vendorRepository.findByCompanyIdAndId(companyId, 30L)).thenReturn(Optional.of(vendor));
        when(billRepository.save(any(Bill.class))).thenAnswer(b -> b.getArgument(0));
        when(purchasesMapper.toBillDto(any())).thenReturn(mock(BillDto.class));

        billService.applyDebitNote(8000L, new ApplyDebitNoteRequest(
                8001L, LocalDate.of(2026, 12, 16), new BigDecimal("150.00"), "Apply to bill"
        ));

        assertEquals(BillStatus.PAID, dn.getStatus());
        assertEquals(0, BigDecimal.ZERO.compareTo(dn.getBalanceDue()));
        assertEquals(BillStatus.PARTIAL, bill.getStatus());
        assertEquals(0, new BigDecimal("350.00").compareTo(bill.getBalanceDue()));
        verify(debitNoteApplicationRepository, times(1)).save(any(DebitNoteApplication.class));

        DebitNoteApplication savedApp = new DebitNoteApplication();
        savedApp.setId(95L);
        savedApp.setCompanyId(companyId);
        savedApp.setDebitNoteId(8000L);
        savedApp.setBillId(8001L);
        savedApp.setAmount(new BigDecimal("150.00"));

        when(debitNoteApplicationRepository.findByCompanyIdAndId(companyId, 95L)).thenReturn(Optional.of(savedApp));
        billService.unapplyDebitNote(8000L, 95L);

        assertEquals(BillStatus.APPROVED, dn.getStatus());
        assertEquals(0, new BigDecimal("150.00").compareTo(dn.getBalanceDue()));
        assertEquals(BillStatus.APPROVED, bill.getStatus());
        assertEquals(0, new BigDecimal("500.00").compareTo(bill.getBalanceDue()));
        verify(debitNoteApplicationRepository, times(1)).delete(savedApp);
    }
}
