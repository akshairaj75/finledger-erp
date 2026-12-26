package com.backend.finledger;

import com.backend.finledger.banking.entity.BankAccount;
import com.backend.finledger.banking.repository.BankAccountRepository;
import com.backend.finledger.common.BusinessException;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.inventory.entity.Item;
import com.backend.finledger.inventory.entity.ItemType;
import com.backend.finledger.inventory.entity.MovementType;
import com.backend.finledger.inventory.entity.StockSourceType;
import com.backend.finledger.inventory.entity.Warehouse;
import com.backend.finledger.inventory.repository.ItemRepository;
import com.backend.finledger.inventory.repository.WarehouseRepository;
import com.backend.finledger.inventory.service.StockService;
import com.backend.finledger.ledger.service.PostingService;
import com.backend.finledger.purchases.dto.BillDto;
import com.backend.finledger.purchases.dto.BillLineRequest;
import com.backend.finledger.purchases.dto.BillRequest;
import com.backend.finledger.purchases.dto.RefundDebitNoteRequest;
import com.backend.finledger.purchases.entity.Bill;
import com.backend.finledger.purchases.entity.BillDocType;
import com.backend.finledger.purchases.entity.BillLine;
import com.backend.finledger.purchases.entity.BillStatus;
import com.backend.finledger.purchases.entity.Vendor;
import com.backend.finledger.purchases.mapper.PurchasesMapper;
import com.backend.finledger.purchases.repository.BillRepository;
import com.backend.finledger.purchases.repository.DebitNoteRefundRepository;
import com.backend.finledger.purchases.repository.VendorRepository;
import com.backend.finledger.purchases.service.impl.BillServiceImpl;
import com.backend.finledger.sales.dto.InvoiceDto;
import com.backend.finledger.sales.dto.ReceiptDto;
import com.backend.finledger.sales.dto.RefundCreditNoteRequest;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceDocType;
import com.backend.finledger.sales.entity.InvoiceLine;
import com.backend.finledger.sales.entity.InvoiceStatus;
import com.backend.finledger.sales.entity.PaymentMethod;
import com.backend.finledger.sales.entity.Receipt;
import com.backend.finledger.sales.entity.ReceiptAllocation;
import com.backend.finledger.sales.entity.ReceiptStatus;
import com.backend.finledger.sales.mapper.SalesMapper;
import com.backend.finledger.sales.repository.CreditNoteRefundRepository;
import com.backend.finledger.sales.repository.CustomerRepository;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.sales.repository.ReceiptRepository;
import com.backend.finledger.sales.service.impl.InvoiceServiceImpl;
import com.backend.finledger.sales.service.impl.ReceiptServiceImpl;
import com.backend.finledger.security.UserPrincipal;
import com.backend.finledger.tax.service.TaxCalculator;
import com.backend.finledger.zatca.validation.ZatcaValidator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FixBatch3UnitTest {

    @BeforeEach
    void setUpAuth() {
        UserPrincipal principal = new UserPrincipal(
                1L, 1L, "admin@test.com", "pw", "ADMIN", true,
                Set.of("INVOICE_VOID", "INVOICE_SEND", "BILL_VOID", "BILL_CREATE", "BILL_APPROVE", "RECEIPT_VOID"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void voidBackDatedInvoiceAndBillUseTodayAsStockReversalDate() {
        // Invoice void
        InvoiceRepository invRepo = mock(InvoiceRepository.class);
        ItemRepository itemRepo = mock(ItemRepository.class);
        WarehouseRepository whRepo = mock(WarehouseRepository.class);
        StockService stockService = mock(StockService.class);
        PostingService postingService = mock(PostingService.class);
        SalesMapper salesMapper = mock(SalesMapper.class);
        CustomerRepository custRepo = mock(CustomerRepository.class);

        Invoice inv = new Invoice();
        inv.setId(10L);
        inv.setCompanyId(1L);
        inv.setInvoiceNo("INV-OLD-1");
        inv.setDocType(InvoiceDocType.INVOICE);
        inv.setStatus(InvoiceStatus.SENT);
        inv.setAmountPaid(BigDecimal.ZERO);
        inv.setInvoiceDate(LocalDate.of(2025, 1, 15));
        inv.setJournalEntryId(100L);
        InvoiceLine invLine = new InvoiceLine();
        invLine.setId(11L);
        invLine.setItemId(5L);
        invLine.setWarehouseId(2L);
        invLine.setQuantity(new BigDecimal("3"));
        invLine.setUnitCost(new BigDecimal("50.00"));
        inv.setLines(List.of(invLine));

        Item item = new Item();
        item.setId(5L);
        item.setItemType(ItemType.INVENTORY);
        when(invRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(inv));
        when(invRepo.save(any())).thenAnswer(a -> a.getArgument(0));
        when(itemRepo.findByCompanyIdAndId(1L, 5L)).thenReturn(Optional.of(item));
        when(custRepo.findByCompanyIdAndId(eq(1L), any())).thenReturn(Optional.empty());
        when(salesMapper.toInvoiceDto(any())).thenReturn(mock(InvoiceDto.class));

        InvoiceServiceImpl invService = new InvoiceServiceImpl(
                invRepo, custRepo, null, null, null, postingService,
                null, new TaxCalculator(), salesMapper, itemRepo, whRepo, stockService, null);
        invService.voidInvoice(10L, "Void back-dated");

        verify(stockService).receiveStock(
                eq(1L), eq(5L), eq(2L), eq(new BigDecimal("3")), eq(new BigDecimal("50.00")),
                eq(MovementType.SALE_RETURN), eq(StockSourceType.INVOICE), eq(10L), eq(11L),
                isNull(), eq(LocalDate.now()));

        // Bill void
        BillRepository billRepo = mock(BillRepository.class);
        VendorRepository vendRepo = mock(VendorRepository.class);
        PurchasesMapper purMapper = mock(PurchasesMapper.class);

        Bill bill = new Bill();
        bill.setId(20L);
        bill.setCompanyId(1L);
        bill.setBillNo("BILL-OLD-1");
        bill.setVendorInvoiceNo("SUP-123");
        bill.setDocType(BillDocType.BILL);
        bill.setStatus(BillStatus.APPROVED);
        bill.setAmountPaid(BigDecimal.ZERO);
        bill.setBillDate(LocalDate.of(2025, 1, 10));
        bill.setJournalEntryId(200L);
        BillLine billLine = new BillLine();
        billLine.setId(21L);
        billLine.setItemId(5L);
        billLine.setWarehouseId(2L);
        billLine.setQuantity(new BigDecimal("4"));
        bill.setLines(List.of(billLine));

        when(billRepo.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(bill));
        when(billRepo.save(any())).thenAnswer(a -> a.getArgument(0));
        when(vendRepo.findByCompanyIdAndId(eq(1L), any())).thenReturn(Optional.empty());
        when(purMapper.toBillDto(any())).thenReturn(mock(BillDto.class));

        BillServiceImpl billService = new BillServiceImpl(
                billRepo, vendRepo, null, null, null, postingService,
                null, new TaxCalculator(), purMapper, itemRepo, whRepo, stockService);
        billService.voidBill(20L, "Void back-dated");

        verify(stockService).issueStock(
                eq(1L), eq(5L), eq(2L), eq(new BigDecimal("4")),
                eq(MovementType.PURCHASE_RETURN), eq(StockSourceType.BILL), eq(20L), eq(21L),
                isNull(), eq(BigDecimal.ZERO), eq(LocalDate.now()));
        assertEquals("SUP-123-VOID-20", bill.getVendorInvoiceNo());
    }

    @Test
    void refundRejectsMismatchedBankCurrency() {
        InvoiceRepository invRepo = mock(InvoiceRepository.class);
        BankAccountRepository bankRepo = mock(BankAccountRepository.class);
        CreditNoteRefundRepository cnRefundRepo = mock(CreditNoteRefundRepository.class);

        Invoice cn = new Invoice();
        cn.setId(30L);
        cn.setCompanyId(1L);
        cn.setDocType(InvoiceDocType.CREDIT_NOTE);
        cn.setStatus(InvoiceStatus.SENT);
        cn.setCurrencyCode("USD");
        cn.setBalanceDue(new BigDecimal("100.00"));
        cn.setTotal(new BigDecimal("100.00"));

        BankAccount sarBank = new BankAccount();
        sarBank.setId(7L);
        sarBank.setCompanyId(1L);
        sarBank.setIsActive(true);
        sarBank.setCurrencyCode("SAR");

        when(invRepo.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(cn));
        when(bankRepo.findByCompanyIdAndId(1L, 7L)).thenReturn(Optional.of(sarBank));

        InvoiceServiceImpl invService = new InvoiceServiceImpl(
                invRepo, null, null, null, null, null,
                null, new TaxCalculator(), null, null, null, null, null);
        invService.setBankAccountRepository(bankRepo);
        invService.setCreditNoteRefundRepository(cnRefundRepo);

        BusinessException cnEx = assertThrows(BusinessException.class,
                () -> invService.refundCreditNote(30L, new RefundCreditNoteRequest(
                        7L, LocalDate.now(), new BigDecimal("50.00"), PaymentMethod.BANK_TRANSFER, null, null)));
        assertEquals("REFUND_CURRENCY_MISMATCH", cnEx.getCode());

        // Debit Note refund currency mismatch
        BillRepository billRepo = mock(BillRepository.class);
        DebitNoteRefundRepository dnRefundRepo = mock(DebitNoteRefundRepository.class);

        Bill dn = new Bill();
        dn.setId(40L);
        dn.setCompanyId(1L);
        dn.setDocType(BillDocType.DEBIT_NOTE);
        dn.setStatus(BillStatus.APPROVED);
        dn.setCurrencyCode("EUR");
        dn.setBalanceDue(new BigDecimal("100.00"));
        dn.setTotal(new BigDecimal("100.00"));

        when(billRepo.findByCompanyIdAndId(1L, 40L)).thenReturn(Optional.of(dn));
        BillServiceImpl billService = new BillServiceImpl(
                billRepo, null, null, null, null, null,
                null, new TaxCalculator(), null, null, null, null);
        billService.setBankAccountRepository(bankRepo);
        billService.setDebitNoteRefundRepository(dnRefundRepo);

        BusinessException dnEx = assertThrows(BusinessException.class,
                () -> billService.refundDebitNote(40L, new RefundDebitNoteRequest(
                        7L, LocalDate.now(), new BigDecimal("50.00"), PaymentMethod.BANK_TRANSFER, null, null)));
        assertEquals("REFUND_CURRENCY_MISMATCH", dnEx.getCode());
    }

    @Test
    void voidedVendorBillAllowsReEnteringSameVendorInvoiceNo() {
        BillRepository billRepo = mock(BillRepository.class);
        VendorRepository vendRepo = mock(VendorRepository.class);
        CompanyRepository companyRepo = mock(CompanyRepository.class);
        PurchasesMapper purMapper = mock(PurchasesMapper.class);

        Vendor vendor = new Vendor();
        vendor.setId(5L);
        vendor.setCompanyId(1L);
        vendor.setName("Acme Supplier");

        Company company = new Company();
        company.setId(1L);
        company.setBaseCurrency("SAR");

        when(vendRepo.findByCompanyIdAndId(1L, 5L)).thenReturn(Optional.of(vendor));
        when(companyRepo.findById(1L)).thenReturn(Optional.of(company));
        when(billRepo.existsByVendorIdAndVendorInvoiceNoAndStatusNot(5L, "SUP-9901", BillStatus.VOID))
                .thenReturn(false);
        when(billRepo.save(any())).thenAnswer(a -> a.getArgument(0));
        when(purMapper.toBillDto(any())).thenReturn(mock(BillDto.class));

        BillServiceImpl service = new BillServiceImpl(
                billRepo, vendRepo, null, mock(com.backend.finledger.ledger.repository.AccountRepository.class),
                companyRepo, null, null, new TaxCalculator(), purMapper, null, null, null);

        // Minimal mock account for line
        var acc = new com.backend.finledger.ledger.entity.Account();
        acc.setId(100L);
        acc.setIsActive(true);
        acc.setIsGroup(false);
        var accRepo = mock(com.backend.finledger.ledger.repository.AccountRepository.class);
        when(accRepo.findByCompanyIdAndId(1L, 100L)).thenReturn(Optional.of(acc));

        BillServiceImpl svc = new BillServiceImpl(
                billRepo, vendRepo, null, accRepo, companyRepo, null,
                null, new TaxCalculator(), purMapper, null, null, null);

        BillRequest req = new BillRequest(
                BillDocType.BILL, "SUP-9901", 5L, LocalDate.now(), LocalDate.now().plusDays(30),
                "SAR", BigDecimal.ONE, null,
                List.of(new BillLineRequest((short) 1, null, 100L, null, "Office Supplies",
                        BigDecimal.ONE, new BigDecimal("100.00"), null, null)));

        assertDoesNotThrow(() -> svc.createBill(req));
        verify(billRepo).existsByVendorIdAndVendorInvoiceNoAndStatusNot(5L, "SUP-9901", BillStatus.VOID);
    }

    @Test
    void voidingReceiptOnPastDueInvoiceRestoresOverdueStatus() {
        ReceiptRepository receiptRepo = mock(ReceiptRepository.class);
        InvoiceRepository invRepo = mock(InvoiceRepository.class);
        PostingService postingService = mock(PostingService.class);
        SalesMapper salesMapper = mock(SalesMapper.class);

        Invoice inv = new Invoice();
        inv.setId(88L);
        inv.setCompanyId(1L);
        inv.setStatus(InvoiceStatus.PAID);
        inv.setTotal(new BigDecimal("100.00"));
        inv.setAmountPaid(new BigDecimal("100.00"));
        inv.setBalanceDue(BigDecimal.ZERO);
        inv.setDueDate(LocalDate.now().minusDays(10));

        Receipt receipt = new Receipt();
        receipt.setId(77L);
        receipt.setCompanyId(1L);
        receipt.setReceiptNo("RCT-001");
        receipt.setStatus(ReceiptStatus.POSTED);
        ReceiptAllocation alloc = new ReceiptAllocation();
        alloc.setInvoiceId(88L);
        alloc.setAmount(new BigDecimal("100.00"));
        receipt.getAllocations().add(alloc);

        when(receiptRepo.findByCompanyIdAndId(1L, 77L)).thenReturn(Optional.of(receipt));
        when(invRepo.findByCompanyIdAndId(1L, 88L)).thenReturn(Optional.of(inv));
        when(receiptRepo.save(any())).thenAnswer(a -> a.getArgument(0));
        when(salesMapper.toReceiptDto(any())).thenReturn(mock(ReceiptDto.class));

        CustomerRepository custRepo = mock(CustomerRepository.class);
        when(custRepo.findByCompanyIdAndId(eq(1L), any())).thenReturn(Optional.empty());
        BankAccountRepository bankRepo = mock(BankAccountRepository.class);
        when(bankRepo.findByCompanyIdAndId(eq(1L), any())).thenReturn(Optional.empty());
        ReceiptServiceImpl service = new ReceiptServiceImpl(
                receiptRepo, custRepo, invRepo, bankRepo, null, postingService, null, salesMapper);

        service.voidReceipt(77L, "Bounced cheque");

        assertEquals(InvoiceStatus.OVERDUE, inv.getStatus());
        assertEquals(0, new BigDecimal("100.00").compareTo(inv.getBalanceDue()));
    }

    @Test
    void zatcaValidatorRejectsSellerNameOver255Utf8Bytes() {
        Company c = new Company();
        c.setLegalName("ش".repeat(130)); // 260 UTF-8 bytes
        c.setTrn("300000000000003");
        c.setCrNumber("1010010000");
        c.setStreetName("King Fahd Rd");
        c.setBuildingNumber("1234");
        c.setDistrict("Olaya");
        c.setCity("Riyadh");
        c.setPostalCode("12345");

        BusinessException ex = assertThrows(BusinessException.class, () -> ZatcaValidator.validateSeller(c));
        assertEquals("ZATCA_SELLER_NAME_TOO_LONG", ex.getCode());
    }
}
