package com.backend.finledger;

import com.backend.finledger.common.BusinessException;

import com.backend.finledger.common.DocType;
import com.backend.finledger.common.NumberSeriesService;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.crm.dto.ConvertToInvoiceResponse;
import com.backend.finledger.crm.entity.Quotation;
import com.backend.finledger.crm.entity.QuotationLine;
import com.backend.finledger.crm.entity.QuotationStatus;
import com.backend.finledger.crm.repository.QuotationRepository;
import com.backend.finledger.inventory.entity.*;
import com.backend.finledger.inventory.repository.ItemRepository;
import com.backend.finledger.inventory.repository.StockBalanceRepository;
import com.backend.finledger.inventory.repository.WarehouseRepository;
import com.backend.finledger.inventory.service.StockService;
import com.backend.finledger.ledger.dto.JournalEntryDto;
import com.backend.finledger.ledger.dto.SourceDocumentPostingRequest;
import com.backend.finledger.ledger.entity.Account;
import com.backend.finledger.ledger.entity.AccountType;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.ledger.service.PostingService;
import com.backend.finledger.sales.dto.DeliveryNoteDto;
import com.backend.finledger.sales.dto.DeliveryNoteLineRequest;
import com.backend.finledger.sales.dto.DeliveryNoteRequest;
import com.backend.finledger.sales.dto.InvoiceDto;
import com.backend.finledger.sales.dto.InvoiceRequest;
import com.backend.finledger.sales.entity.Customer;
import com.backend.finledger.sales.entity.DeliveryNote;
import com.backend.finledger.sales.entity.DeliveryNoteLine;
import com.backend.finledger.sales.entity.DeliveryNoteStatus;
import com.backend.finledger.sales.repository.CustomerRepository;
import com.backend.finledger.sales.repository.DeliveryNoteRepository;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.sales.service.InvoiceService;
import com.backend.finledger.sales.service.impl.DeliveryNoteServiceImpl;
import com.backend.finledger.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DeliveryNoteTest {

    @Mock private DeliveryNoteRepository deliveryNoteRepository;
    @Mock private QuotationRepository quotationRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private ItemRepository itemRepository;
    @Mock private WarehouseRepository warehouseRepository;
    @Mock private StockBalanceRepository stockBalanceRepository;
    @Mock private AccountRepository accountRepository;
    @Mock private CompanyRepository companyRepository;
    @Mock private InvoiceRepository invoiceRepository;
    @Mock private NumberSeriesService numberSeriesService;
    @Mock private StockService stockService;
    @Mock private PostingService postingService;
    @Mock private InvoiceService invoiceService;

    private DeliveryNoteServiceImpl service;

    @BeforeEach
    void setUp() {
        UserPrincipal principal = new UserPrincipal(1L, 1L, "admin@test.com", "pw", "Admin", true, Set.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        service = new DeliveryNoteServiceImpl(
                deliveryNoteRepository, quotationRepository, customerRepository, itemRepository,
                warehouseRepository, accountRepository, companyRepository, invoiceRepository,
                numberSeriesService, stockService, postingService, invoiceService);
        service.setStockBalanceRepository(stockBalanceRepository);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createFromAcceptedQuotationCopiesLinesAndAssignsDlvNumber() {
        Quotation q = new Quotation();
        q.setId(10L);
        q.setCompanyId(1L);
        q.setQuotationNo("QT-0010");
        q.setCustomerId(20L);
        q.setStatus(QuotationStatus.ACCEPTED);

        QuotationLine ql = new QuotationLine();
        ql.setId(101L);
        ql.setLineNo((short) 1);
        ql.setItemId(30L);
        ql.setDescription("Air Purifier");
        ql.setQuantity(new BigDecimal("3"));
        q.getLines().add(ql);

        Customer cust = new Customer();
        cust.setId(20L);
        cust.setName("Acme LLC");
        cust.setBillingAddress("Riyadh");

        Warehouse wh = new Warehouse();
        wh.setId(5L);
        wh.setName("Main WH");

        when(quotationRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(q));
        when(deliveryNoteRepository.findByCompanyIdAndQuotationId(1L, 10L)).thenReturn(List.of());
        when(customerRepository.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(cust));
        when(warehouseRepository.findFirstByCompanyIdAndIsDefaultTrue(1L)).thenReturn(Optional.of(wh));
        when(numberSeriesService.generateNextNumber(1L, DocType.DELIVERY_NOTE)).thenReturn("DLV-0001");
        when(deliveryNoteRepository.save(any(DeliveryNote.class))).thenAnswer(inv -> {
            DeliveryNote d = inv.getArgument(0);
            d.setId(77L);
            return d;
        });

        DeliveryNoteDto dto = service.createFromQuotation(10L);
        assertEquals("DLV-0001", dto.deliveryNo());
        assertEquals(DeliveryNoteStatus.DRAFT, dto.status());
        assertEquals(1, dto.lines().size());
        assertEquals(0, dto.lines().get(0).quantity().compareTo(new BigDecimal("3")));
    }

    @Test
    void dispatchIssuesStockWithReservationAndPostsCogsJournal() {
        DeliveryNote dn = new DeliveryNote();
        dn.setId(77L);
        dn.setCompanyId(1L);
        dn.setDeliveryNo("DLV-0001");
        dn.setQuotationId(10L);
        dn.setCustomerId(20L);
        dn.setWarehouseId(5L);
        dn.setDeliveryDate(LocalDate.now());
        dn.setStatus(DeliveryNoteStatus.DRAFT);

        DeliveryNoteLine dnl = new DeliveryNoteLine();
        dnl.setId(201L);
        dnl.setLineNo((short) 1);
        dnl.setQuotationLineId(101L);
        dnl.setItemId(30L);
        dnl.setDescription("Air Purifier");
        dnl.setQuantity(new BigDecimal("3"));
        dnl.setWarehouseId(5L);
        dn.addLine(dnl);

        Quotation q = new Quotation();
        q.setId(10L);
        q.setCompanyId(1L);
        QuotationLine ql = new QuotationLine();
        ql.setId(101L);
        ql.setItemId(30L);
        ql.setQuantity(new BigDecimal("3"));
        q.addLine(ql);

        Company company = new Company();
        company.setId(1L);
        company.setBaseCurrency("SAR");

        Item item = new Item();
        item.setId(30L);
        item.setItemType(ItemType.INVENTORY);
        item.setCogsAccountId(51L);
        item.setInventoryAccountId(14L);

        StockMovement sm = new StockMovement();
        sm.setUnitCost(new BigDecimal("100.0000"));

        JournalEntryDto je = mock(JournalEntryDto.class);
        when(je.id()).thenReturn(901L);

        Warehouse defaultWh = new Warehouse();
        defaultWh.setId(5L);
        when(warehouseRepository.findFirstByCompanyIdAndIsDefaultTrue(1L)).thenReturn(Optional.of(defaultWh));
        when(quotationRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(q));
        when(deliveryNoteRepository.findByCompanyIdAndId(1L, 77L)).thenReturn(Optional.of(dn));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(itemRepository.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(item));
        when(stockService.issueStock(eq(1L), eq(30L), eq(5L), eq(new BigDecimal("3")),
                eq(MovementType.SALE), eq(StockSourceType.DELIVERY_NOTE), eq(77L), eq(201L), any(), eq(new BigDecimal("3")), any()))
                .thenReturn(sm);
        when(postingService.postDocument(any(SourceDocumentPostingRequest.class))).thenReturn(je);
        when(deliveryNoteRepository.save(any(DeliveryNote.class))).thenAnswer(inv -> inv.getArgument(0));

        DeliveryNoteDto res = service.dispatchDeliveryNote(77L);
        assertEquals(DeliveryNoteStatus.DISPATCHED, res.status());
        assertEquals(901L, res.journalEntryId());
    }

    @Test
    void convertToInvoiceLinksDeliveryNoteIdSoInvoiceSkipsDoubleStockIssue() {
        DeliveryNote dn = new DeliveryNote();
        dn.setId(77L);
        dn.setCompanyId(1L);
        dn.setDeliveryNo("DLV-0001");
        dn.setQuotationId(10L);
        dn.setCustomerId(20L);
        dn.setWarehouseId(5L);
        dn.setStatus(DeliveryNoteStatus.DISPATCHED);

        DeliveryNoteLine dnl = new DeliveryNoteLine();
        dnl.setLineNo((short) 1);
        dnl.setQuotationLineId(101L);
        dnl.setItemId(30L);
        dnl.setDescription("Air Purifier");
        dnl.setQuantity(new BigDecimal("3"));
        dn.addLine(dnl);

        Quotation q = new Quotation();
        q.setId(10L);
        q.setQuotationNo("QT-0010");
        q.setCurrencyCode("SAR");
        QuotationLine ql = new QuotationLine();
        ql.setId(101L);
        ql.setUnitPrice(new BigDecimal("250"));
        ql.setDiscountPct(BigDecimal.ZERO);
        q.getLines().add(ql);

        Account inc = new Account();
        inc.setId(41L);
        inc.setAccountType(AccountType.INCOME);

        Item item = new Item();
        item.setId(30L);
        item.setIncomeAccountId(41L);

        InvoiceDto invDto = mock(InvoiceDto.class);
        when(invDto.id()).thenReturn(500L);
        when(invDto.invoiceNo()).thenReturn("INV-0500");

        when(deliveryNoteRepository.findByCompanyIdAndId(1L, 77L)).thenReturn(Optional.of(dn));
        when(quotationRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(q));
        when(accountRepository.findByCompanyIdAndCode(1L, "4100")).thenReturn(Optional.of(inc));
        when(itemRepository.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(item));
        when(invoiceService.createInvoice(any(InvoiceRequest.class))).thenReturn(invDto);

        ConvertToInvoiceResponse res = service.convertToInvoice(77L);
        ArgumentCaptor<InvoiceRequest> captor = ArgumentCaptor.forClass(InvoiceRequest.class);
        verify(invoiceService).createInvoice(captor.capture());
        assertEquals(77L, captor.getValue().deliveryNoteId());
        assertEquals(DeliveryNoteStatus.INVOICED, dn.getStatus());
        assertEquals(QuotationStatus.INVOICED, q.getStatus());
        assertEquals(500L, res.invoiceId());
    }

    @Test
    void dispatchFromNonDefaultWarehouseReleasesReservationInDefaultWarehouse() {
        DeliveryNote dn = new DeliveryNote();
        dn.setId(77L);
        dn.setCompanyId(1L);
        dn.setDeliveryNo("DLV-0001");
        dn.setQuotationId(10L);
        dn.setCustomerId(20L);
        dn.setWarehouseId(6L);
        dn.setDeliveryDate(LocalDate.now());
        dn.setStatus(DeliveryNoteStatus.DRAFT);

        DeliveryNoteLine dnl = new DeliveryNoteLine();
        dnl.setId(201L);
        dnl.setLineNo((short) 1);
        dnl.setQuotationLineId(101L);
        dnl.setItemId(30L);
        dnl.setDescription("Air Purifier");
        dnl.setQuantity(new BigDecimal("3"));
        dnl.setWarehouseId(6L);
        dn.addLine(dnl);

        Quotation q = new Quotation();
        q.setId(10L);
        QuotationLine ql = new QuotationLine();
        ql.setId(101L);
        ql.setItemId(30L);
        ql.setQuantity(new BigDecimal("3"));
        q.getLines().add(ql);

        Warehouse defaultWh = new Warehouse();
        defaultWh.setId(5L);

        Company company = new Company();
        company.setId(1L);
        company.setBaseCurrency("SAR");

        Item item = new Item();
        item.setId(30L);
        item.setItemType(ItemType.INVENTORY);
        item.setCogsAccountId(51L);
        item.setInventoryAccountId(13L);

        StockMovement sm = new StockMovement();
        sm.setUnitCost(new BigDecimal("100.0000"));

        StockBalance defaultBalance = new StockBalance(30L, 5L);
        defaultBalance.setQtyOnHand(new BigDecimal("5"));
        defaultBalance.setQtyReserved(new BigDecimal("3"));

        JournalEntryDto je = mock(JournalEntryDto.class);
        when(je.id()).thenReturn(902L);
        when(postingService.postDocument(any(SourceDocumentPostingRequest.class))).thenReturn(je);

        when(deliveryNoteRepository.findByCompanyIdAndId(1L, 77L)).thenReturn(Optional.of(dn));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(warehouseRepository.findFirstByCompanyIdAndIsDefaultTrue(1L)).thenReturn(Optional.of(defaultWh));
        when(quotationRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(q));
        when(itemRepository.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(item));
        when(stockService.issueStock(eq(1L), eq(30L), eq(6L), eq(new BigDecimal("3")),
                eq(MovementType.SALE), eq(StockSourceType.DELIVERY_NOTE), eq(77L), eq(201L), any(), eq(BigDecimal.ZERO), any()))
                .thenReturn(sm);
        when(stockBalanceRepository.findByItemIdAndWarehouseIdWithLock(30L, 5L)).thenReturn(Optional.of(defaultBalance));
        when(deliveryNoteRepository.save(any(DeliveryNote.class))).thenAnswer(inv -> inv.getArgument(0));

        DeliveryNoteDto res = service.dispatchDeliveryNote(77L);
        assertEquals(DeliveryNoteStatus.DISPATCHED, res.status());
        assertEquals(0, defaultBalance.getQtyReserved().compareTo(BigDecimal.ZERO));
    }

    @Test
    void partialDeliveryDispatchReleasesRemainingQuotedReservation() {
        DeliveryNote dn = new DeliveryNote();
        dn.setId(77L);
        dn.setCompanyId(1L);
        dn.setDeliveryNo("DLV-0001");
        dn.setQuotationId(10L);
        dn.setCustomerId(20L);
        dn.setWarehouseId(5L);
        dn.setDeliveryDate(LocalDate.now());
        dn.setStatus(DeliveryNoteStatus.DRAFT);

        DeliveryNoteLine dnl = new DeliveryNoteLine();
        dnl.setId(201L);
        dnl.setLineNo((short) 1);
        dnl.setQuotationLineId(101L);
        dnl.setItemId(30L);
        dnl.setDescription("Air Purifier");
        dnl.setQuantity(new BigDecimal("3"));
        dnl.setWarehouseId(5L);
        dn.addLine(dnl);

        Quotation q = new Quotation();
        q.setId(10L);
        QuotationLine ql = new QuotationLine();
        ql.setId(101L);
        ql.setItemId(30L);
        ql.setQuantity(new BigDecimal("5"));
        q.getLines().add(ql);

        Warehouse defaultWh = new Warehouse();
        defaultWh.setId(5L);

        Company company = new Company();
        company.setId(1L);
        company.setBaseCurrency("SAR");

        Item item = new Item();
        item.setId(30L);
        item.setItemType(ItemType.INVENTORY);
        item.setCogsAccountId(51L);
        item.setInventoryAccountId(13L);

        StockMovement sm = new StockMovement();
        sm.setUnitCost(new BigDecimal("100.0000"));

        StockBalance defaultBalance = new StockBalance(30L, 5L);
        defaultBalance.setQtyOnHand(new BigDecimal("5"));
        // Simulate issueStock already consumed 3, leaving 2 reserved
        defaultBalance.setQtyReserved(new BigDecimal("2"));

        JournalEntryDto je = mock(JournalEntryDto.class);
        when(je.id()).thenReturn(903L);
        when(postingService.postDocument(any(SourceDocumentPostingRequest.class))).thenReturn(je);

        when(deliveryNoteRepository.findByCompanyIdAndId(1L, 77L)).thenReturn(Optional.of(dn));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(warehouseRepository.findFirstByCompanyIdAndIsDefaultTrue(1L)).thenReturn(Optional.of(defaultWh));
        when(quotationRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(q));
        when(itemRepository.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(item));
        when(stockService.issueStock(eq(1L), eq(30L), eq(5L), eq(new BigDecimal("3")),
                eq(MovementType.SALE), eq(StockSourceType.DELIVERY_NOTE), eq(77L), eq(201L), any(), eq(new BigDecimal("3")), any()))
                .thenReturn(sm);
        when(stockBalanceRepository.findByItemIdAndWarehouseIdWithLock(30L, 5L)).thenReturn(Optional.of(defaultBalance));
        when(deliveryNoteRepository.save(any(DeliveryNote.class))).thenAnswer(inv -> inv.getArgument(0));

        DeliveryNoteDto res = service.dispatchDeliveryNote(77L);
        assertEquals(DeliveryNoteStatus.DISPATCHED, res.status());
        assertEquals(0, defaultBalance.getQtyReserved().compareTo(BigDecimal.ZERO));
    }

    @Test
    void updateDeliveryNoteRejectsQuantityExceedingQuotation() {
        DeliveryNote dn = new DeliveryNote();
        dn.setId(77L);
        dn.setCompanyId(1L);
        dn.setQuotationId(10L);
        dn.setStatus(DeliveryNoteStatus.DRAFT);

        Quotation q = new Quotation();
        q.setId(10L);
        q.setCompanyId(1L);
        QuotationLine ql = new QuotationLine();
        ql.setId(101L);
        ql.setItemId(30L);
        ql.setQuantity(new BigDecimal("5"));
        q.addLine(ql);

        when(deliveryNoteRepository.findByCompanyIdAndId(1L, 77L)).thenReturn(Optional.of(dn));
        when(quotationRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(q));

        DeliveryNoteRequest req = new DeliveryNoteRequest(
                LocalDate.now(), 5L, null, null, null, null,
                List.of(new DeliveryNoteLineRequest((short) 1, 101L, 30L, "Widget", new BigDecimal("8"), 5L))
        );
        BusinessException ex = assertThrows(BusinessException.class, () -> service.updateDeliveryNote(77L, req));
        assertEquals("DELIVERY_NOTE_QTY_EXCEEDS_QUOTATION", ex.getCode());
    }

    @Test
    void updateDeliveryNoteRejectsUnquotedOrMismatchedLine() {
        DeliveryNote dn = new DeliveryNote();
        dn.setId(77L);
        dn.setCompanyId(1L);
        dn.setQuotationId(10L);
        dn.setStatus(DeliveryNoteStatus.DRAFT);

        Quotation q = new Quotation();
        q.setId(10L);
        q.setCompanyId(1L);
        QuotationLine ql = new QuotationLine();
        ql.setId(101L);
        ql.setItemId(30L);
        ql.setQuantity(new BigDecimal("5"));
        q.addLine(ql);

        when(deliveryNoteRepository.findByCompanyIdAndId(1L, 77L)).thenReturn(Optional.of(dn));
        when(quotationRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(q));

        DeliveryNoteRequest unquotedReq = new DeliveryNoteRequest(
                LocalDate.now(), 5L, null, null, null, null,
                List.of(new DeliveryNoteLineRequest((short) 1, null, 30L, "Extra", new BigDecimal("1"), 5L))
        );
        assertEquals("DELIVERY_NOTE_LINE_NOT_IN_QUOTATION",
                assertThrows(BusinessException.class, () -> service.updateDeliveryNote(77L, unquotedReq)).getCode());

        DeliveryNoteRequest wrongItemReq = new DeliveryNoteRequest(
                LocalDate.now(), 5L, null, null, null, null,
                List.of(new DeliveryNoteLineRequest((short) 1, 101L, 99L, "Wrong Item", new BigDecimal("2"), 5L))
        );
        assertEquals("DELIVERY_NOTE_LINE_NOT_IN_QUOTATION",
                assertThrows(BusinessException.class, () -> service.updateDeliveryNote(77L, wrongItemReq)).getCode());
    }

    @Test
    void updateDeliveryNoteRejectsDuplicateQuotationLine() {
        DeliveryNote dn = new DeliveryNote();
        dn.setId(77L);
        dn.setCompanyId(1L);
        dn.setQuotationId(10L);
        dn.setStatus(DeliveryNoteStatus.DRAFT);

        Quotation q = new Quotation();
        q.setId(10L);
        q.setCompanyId(1L);
        QuotationLine ql = new QuotationLine();
        ql.setId(101L);
        ql.setItemId(30L);
        ql.setQuantity(new BigDecimal("5"));
        q.addLine(ql);

        when(deliveryNoteRepository.findByCompanyIdAndId(1L, 77L)).thenReturn(Optional.of(dn));
        when(quotationRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(q));

        DeliveryNoteRequest dupReq = new DeliveryNoteRequest(
                LocalDate.now(), 5L, null, null, null, null,
                List.of(
                        new DeliveryNoteLineRequest((short) 1, 101L, 30L, "Widget", new BigDecimal("4"), 5L),
                        new DeliveryNoteLineRequest((short) 2, 101L, 30L, "Widget", new BigDecimal("4"), 5L)
                )
        );
        assertEquals("DELIVERY_NOTE_DUPLICATE_LINE",
                assertThrows(BusinessException.class, () -> service.updateDeliveryNote(77L, dupReq)).getCode());
    }

    @Test
    void dispatchRejectsQuantityExceedingQuotation() {
        DeliveryNote dn = new DeliveryNote();
        dn.setId(77L);
        dn.setCompanyId(1L);
        dn.setQuotationId(10L);
        dn.setWarehouseId(5L);
        dn.setStatus(DeliveryNoteStatus.DRAFT);

        DeliveryNoteLine dnl = new DeliveryNoteLine();
        dnl.setId(201L);
        dnl.setLineNo((short) 1);
        dnl.setQuotationLineId(101L);
        dnl.setItemId(30L);
        dnl.setDescription("Widget");
        dnl.setQuantity(new BigDecimal("8"));
        dnl.setWarehouseId(5L);
        dn.addLine(dnl);

        Quotation q = new Quotation();
        q.setId(10L);
        q.setCompanyId(1L);
        QuotationLine ql = new QuotationLine();
        ql.setId(101L);
        ql.setItemId(30L);
        ql.setQuantity(new BigDecimal("5"));
        q.addLine(ql);

        Company company = new Company();
        company.setId(1L);
        company.setBaseCurrency("SAR");

        when(deliveryNoteRepository.findByCompanyIdAndId(1L, 77L)).thenReturn(Optional.of(dn));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(quotationRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(q));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.dispatchDeliveryNote(77L));
        assertEquals("DELIVERY_NOTE_QTY_EXCEEDS_QUOTATION", ex.getCode());
    }

    @Test
    void convertToInvoiceUsesRequestedInvoiceDate() {
        DeliveryNote dn = new DeliveryNote();
        dn.setId(77L);
        dn.setCompanyId(1L);
        dn.setDeliveryNo("DLV-0077");
        dn.setCustomerId(20L);
        dn.setDeliveryDate(LocalDate.of(2026, 9, 15));
        dn.setStatus(DeliveryNoteStatus.DISPATCHED);

        DeliveryNoteLine dnl = new DeliveryNoteLine();
        dnl.setLineNo((short) 1);
        dnl.setItemId(30L);
        dnl.setDescription("Widget");
        dnl.setQuantity(new BigDecimal("2"));
        dnl.setWarehouseId(5L);
        dn.addLine(dnl);

        Account incomeAcc = new Account();
        incomeAcc.setId(400L);
        incomeAcc.setCode("4100");
        incomeAcc.setAccountType(AccountType.INCOME);

        Item item = new Item();
        item.setId(30L);
        item.setIncomeAccountId(400L);

        InvoiceDto invDto = mock(InvoiceDto.class);
        when(invDto.id()).thenReturn(500L);
        when(invDto.invoiceNo()).thenReturn("DRAFT-500");

        when(deliveryNoteRepository.findByCompanyIdAndId(1L, 77L)).thenReturn(Optional.of(dn));
        when(accountRepository.findByCompanyIdAndCode(1L, "4100")).thenReturn(Optional.of(incomeAcc));
        when(itemRepository.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(item));
        when(invoiceService.createInvoice(any(InvoiceRequest.class))).thenReturn(invDto);

        LocalDate chosenDate = LocalDate.of(2026, 9, 15);
        service.convertToInvoice(77L, chosenDate);

        ArgumentCaptor<InvoiceRequest> captor = ArgumentCaptor.forClass(InvoiceRequest.class);
        verify(invoiceService).createInvoice(captor.capture());
        assertEquals(chosenDate, captor.getValue().invoiceDate());
    }

    @Test
    void partialDispatchWithBackorderCreatesDraftBackorderAndKeepsReservation() {
        DeliveryNote dn = new DeliveryNote();
        dn.setId(77L);
        dn.setCompanyId(1L);
        dn.setDeliveryNo("DLV-0001");
        dn.setQuotationId(10L);
        dn.setCustomerId(20L);
        dn.setWarehouseId(5L);
        dn.setDeliveryDate(LocalDate.now());
        dn.setStatus(DeliveryNoteStatus.DRAFT);

        DeliveryNoteLine dnl = new DeliveryNoteLine();
        dnl.setId(201L);
        dnl.setLineNo((short) 1);
        dnl.setQuotationLineId(101L);
        dnl.setItemId(30L);
        dnl.setDescription("Air Purifier");
        dnl.setQuantity(new BigDecimal("3"));
        dnl.setWarehouseId(5L);
        dn.addLine(dnl);

        Quotation q = new Quotation();
        q.setId(10L);
        QuotationLine ql = new QuotationLine();
        ql.setId(101L);
        ql.setItemId(30L);
        ql.setQuantity(new BigDecimal("5"));
        q.getLines().add(ql);

        Warehouse defaultWh = new Warehouse();
        defaultWh.setId(5L);

        Company company = new Company();
        company.setId(1L);
        company.setBaseCurrency("SAR");

        Item item = new Item();
        item.setId(30L);
        item.setItemType(ItemType.INVENTORY);
        item.setCogsAccountId(51L);
        item.setInventoryAccountId(13L);

        StockMovement sm = new StockMovement();
        sm.setUnitCost(new BigDecimal("100.0000"));

        JournalEntryDto je = mock(JournalEntryDto.class);
        when(je.id()).thenReturn(904L);
        when(postingService.postDocument(any(SourceDocumentPostingRequest.class))).thenReturn(je);

        when(deliveryNoteRepository.findByCompanyIdAndId(1L, 77L)).thenReturn(Optional.of(dn));
        when(deliveryNoteRepository.findByCompanyIdAndQuotationId(1L, 10L)).thenReturn(List.of(dn));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(warehouseRepository.findFirstByCompanyIdAndIsDefaultTrue(1L)).thenReturn(Optional.of(defaultWh));
        when(quotationRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(q));
        when(itemRepository.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(item));
        when(stockService.issueStock(eq(1L), eq(30L), eq(5L), eq(new BigDecimal("3")),
                eq(MovementType.SALE), eq(StockSourceType.DELIVERY_NOTE), eq(77L), eq(201L), any(), eq(new BigDecimal("3")), any()))
                .thenReturn(sm);
        when(numberSeriesService.generateNextNumber(1L, DocType.DELIVERY_NOTE)).thenReturn("DLV-0002");
        when(deliveryNoteRepository.save(any(DeliveryNote.class))).thenAnswer(inv -> inv.getArgument(0));

        DeliveryNoteDto res = service.dispatchDeliveryNote(77L, true);
        assertEquals(DeliveryNoteStatus.DISPATCHED, res.status());

        // Verify backorder DN was saved for remaining 2 units
        ArgumentCaptor<DeliveryNote> savedCaptor = ArgumentCaptor.forClass(DeliveryNote.class);
        verify(deliveryNoteRepository, times(2)).save(savedCaptor.capture());
        DeliveryNote backorder = savedCaptor.getAllValues().get(1);
        assertEquals(DeliveryNoteStatus.DRAFT, backorder.getStatus());
        assertEquals(77L, backorder.getParentDeliveryNoteId());
        assertEquals("DLV-0002", backorder.getDeliveryNo());
        assertEquals(1, backorder.getLines().size());
        assertEquals(0, new BigDecimal("2").compareTo(backorder.getLines().get(0).getQuantity()));

        // Reservation for the remaining 2 units must NOT be released
        verify(stockBalanceRepository, never()).findByItemIdAndWarehouseIdWithLock(anyLong(), anyLong());
    }

    @Test
    void cumulativeCapRejectsSecondDeliveryNoteExceedingRemainingQuotationQty() {
        DeliveryNote firstDn = new DeliveryNote();
        firstDn.setId(77L);
        firstDn.setCompanyId(1L);
        firstDn.setQuotationId(10L);
        firstDn.setStatus(DeliveryNoteStatus.DISPATCHED);
        DeliveryNoteLine firstLine = new DeliveryNoteLine();
        firstLine.setQuotationLineId(101L);
        firstLine.setItemId(30L);
        firstLine.setQuantity(new BigDecimal("3"));
        firstDn.addLine(firstLine);

        DeliveryNote secondDn = new DeliveryNote();
        secondDn.setId(78L);
        secondDn.setCompanyId(1L);
        secondDn.setQuotationId(10L);
        secondDn.setStatus(DeliveryNoteStatus.DRAFT);

        Quotation q = new Quotation();
        q.setId(10L);
        QuotationLine ql = new QuotationLine();
        ql.setId(101L);
        ql.setItemId(30L);
        ql.setQuantity(new BigDecimal("5"));
        q.getLines().add(ql);

        when(deliveryNoteRepository.findByCompanyIdAndId(1L, 78L)).thenReturn(Optional.of(secondDn));
        when(deliveryNoteRepository.findByCompanyIdAndQuotationId(1L, 10L)).thenReturn(List.of(firstDn, secondDn));
        when(quotationRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(q));

        DeliveryNoteRequest req = new DeliveryNoteRequest(
                LocalDate.now(), 5L, null, null, null, null,
                List.of(new DeliveryNoteLineRequest((short) 1, 101L, 30L, "Widget", new BigDecimal("3"), 5L))
        );
        BusinessException ex = assertThrows(BusinessException.class, () -> service.updateDeliveryNote(78L, req));
        assertEquals("DELIVERY_NOTE_QTY_EXCEEDS_QUOTATION", ex.getCode());
    }

    @Test
    void getDeliveryNoteByIdReportsShortageAndReadyStockStatus() {
        DeliveryNote dn = new DeliveryNote();
        dn.setId(77L);
        dn.setCompanyId(1L);
        dn.setCustomerId(20L);
        dn.setWarehouseId(5L);
        dn.setStatus(DeliveryNoteStatus.DRAFT);
        DeliveryNoteLine dnl = new DeliveryNoteLine();
        dnl.setItemId(30L);
        dnl.setQuantity(new BigDecimal("5"));
        dnl.setWarehouseId(5L);
        dn.addLine(dnl);

        Item item = new Item();
        item.setId(30L);
        item.setItemType(ItemType.INVENTORY);

        StockBalance balance = new StockBalance(30L, 5L);
        balance.setQtyOnHand(new BigDecimal("3"));

        when(deliveryNoteRepository.findByCompanyIdAndId(1L, 77L)).thenReturn(Optional.of(dn));
        when(itemRepository.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(item));
        when(stockBalanceRepository.findByItemIdAndWarehouseId(30L, 5L)).thenReturn(Optional.of(balance));

        assertEquals("SHORTAGE", service.getDeliveryNoteById(77L).stockStatus());

        balance.setQtyOnHand(new BigDecimal("5"));
        assertEquals("READY", service.getDeliveryNoteById(77L).stockStatus());
    }

    @Test
    void dispatchFallbackUsesInventory1300NeverVat1400() {
        DeliveryNote dn = new DeliveryNote();
        dn.setId(77L);
        dn.setCompanyId(1L);
        dn.setDeliveryNo("DLV-0099");
        dn.setQuotationId(10L);
        dn.setCustomerId(20L);
        dn.setWarehouseId(5L);
        dn.setDeliveryDate(LocalDate.now());
        dn.setStatus(DeliveryNoteStatus.DRAFT);

        DeliveryNoteLine dnl = new DeliveryNoteLine();
        dnl.setId(201L);
        dnl.setLineNo((short) 1);
        dnl.setQuotationLineId(101L);
        dnl.setItemId(30L);
        dnl.setDescription("Widget");
        dnl.setQuantity(new BigDecimal("2"));
        dnl.setWarehouseId(5L);
        dn.addLine(dnl);

        Quotation q = new Quotation();
        q.setId(10L);
        q.setCompanyId(1L);
        QuotationLine ql = new QuotationLine();
        ql.setId(101L);
        ql.setItemId(30L);
        ql.setQuantity(new BigDecimal("2"));
        q.addLine(ql);

        Company company = new Company();
        company.setId(1L);
        company.setBaseCurrency("SAR");

        Item item = new Item();
        item.setId(30L);
        item.setSku("WID-01");
        item.setItemType(ItemType.INVENTORY);
        // No explicit cogsAccountId or inventoryAccountId on the item

        Account cogsAcc = new Account();
        cogsAcc.setId(510L);
        cogsAcc.setCode("5100");
        Account invAcc = new Account();
        invAcc.setId(130L);
        invAcc.setCode("1300");

        StockMovement sm = new StockMovement();
        sm.setUnitCost(new BigDecimal("100.0000"));

        JournalEntryDto je = mock(JournalEntryDto.class);
        when(je.id()).thenReturn(909L);

        Warehouse defaultWh = new Warehouse();
        defaultWh.setId(5L);

        when(warehouseRepository.findFirstByCompanyIdAndIsDefaultTrue(1L)).thenReturn(Optional.of(defaultWh));
        when(quotationRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(q));
        when(deliveryNoteRepository.findByCompanyIdAndId(1L, 77L)).thenReturn(Optional.of(dn));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(itemRepository.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(item));
        when(accountRepository.findByCompanyIdAndCode(1L, "5100")).thenReturn(Optional.of(cogsAcc));
        when(accountRepository.findByCompanyIdAndCode(1L, "1300")).thenReturn(Optional.of(invAcc));
        when(stockService.issueStock(eq(1L), eq(30L), eq(5L), eq(new BigDecimal("2")),
                eq(MovementType.SALE), eq(StockSourceType.DELIVERY_NOTE), eq(77L), eq(201L), any(), eq(new BigDecimal("2")), any()))
                .thenReturn(sm);
        when(postingService.postDocument(any(SourceDocumentPostingRequest.class))).thenReturn(je);
        when(deliveryNoteRepository.save(any(DeliveryNote.class))).thenAnswer(inv -> inv.getArgument(0));

        DeliveryNoteDto res = service.dispatchDeliveryNote(77L);
        assertEquals(DeliveryNoteStatus.DISPATCHED, res.status());
        assertEquals(909L, res.journalEntryId());

        ArgumentCaptor<SourceDocumentPostingRequest> postCaptor = ArgumentCaptor.forClass(SourceDocumentPostingRequest.class);
        verify(postingService).postDocument(postCaptor.capture());
        assertEquals(2, postCaptor.getValue().lines().size());
        assertEquals(510L, postCaptor.getValue().lines().get(0).accountId());
        assertEquals(0, new BigDecimal("200.00").compareTo(postCaptor.getValue().lines().get(0).debit()));
        assertEquals(130L, postCaptor.getValue().lines().get(1).accountId());
        assertEquals(0, new BigDecimal("200.00").compareTo(postCaptor.getValue().lines().get(1).credit()));

        verify(accountRepository, never()).findByCompanyIdAndCode(1L, "1400");
    }

    @Test
    void convertToInvoiceForwardsCustomDueDateAndNotes() {
        DeliveryNote dn = new DeliveryNote();
        dn.setId(88L);
        dn.setCompanyId(1L);
        dn.setDeliveryNo("DLV-0002");
        dn.setQuotationId(10L);
        dn.setCustomerId(20L);
        dn.setWarehouseId(5L);
        dn.setNotes("Original DN note");
        dn.setStatus(DeliveryNoteStatus.DISPATCHED);

        DeliveryNoteLine dnl = new DeliveryNoteLine();
        dnl.setLineNo((short) 1);
        dnl.setQuotationLineId(101L);
        dnl.setItemId(30L);
        dnl.setDescription("Air Purifier");
        dnl.setQuantity(new BigDecimal("2"));
        dn.addLine(dnl);

        Quotation q = new Quotation();
        q.setId(10L);
        q.setQuotationNo("QT-0010");
        q.setCurrencyCode("SAR");
        QuotationLine ql = new QuotationLine();
        ql.setId(101L);
        ql.setUnitPrice(new BigDecimal("250"));
        ql.setDiscountPct(BigDecimal.ZERO);
        q.getLines().add(ql);

        Account inc = new Account();
        inc.setId(41L);
        inc.setAccountType(AccountType.INCOME);

        Item item = new Item();
        item.setId(30L);
        item.setIncomeAccountId(41L);

        InvoiceDto invDto = mock(InvoiceDto.class);
        when(invDto.id()).thenReturn(501L);
        when(invDto.invoiceNo()).thenReturn("INV-0501");

        when(deliveryNoteRepository.findByCompanyIdAndId(1L, 88L)).thenReturn(Optional.of(dn));
        when(quotationRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(q));
        when(accountRepository.findByCompanyIdAndCode(1L, "4100")).thenReturn(Optional.of(inc));
        when(itemRepository.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(item));
        when(invoiceService.createInvoice(any(InvoiceRequest.class))).thenReturn(invDto);

        LocalDate invoiceDate = LocalDate.of(2026, 9, 15);
        LocalDate dueDate = LocalDate.of(2026, 10, 30);
        ConvertToInvoiceResponse res = service.convertToInvoice(88L, invoiceDate, dueDate, "  Net 45 days custom terms  ");

        ArgumentCaptor<InvoiceRequest> captor = ArgumentCaptor.forClass(InvoiceRequest.class);
        verify(invoiceService).createInvoice(captor.capture());
        assertEquals(invoiceDate, captor.getValue().invoiceDate());
        assertEquals(dueDate, captor.getValue().dueDate());
        assertEquals("Net 45 days custom terms", captor.getValue().notes());
        assertEquals(501L, res.invoiceId());
    }
}

