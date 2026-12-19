package com.backend.finledger;

import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.NumberSeriesService;
import com.backend.finledger.common.mail.MailService;
import com.backend.finledger.tax.service.TaxCalculator;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.crm.repository.QuotationRepository;
import com.backend.finledger.inventory.entity.Item;
import com.backend.finledger.inventory.entity.Warehouse;
import com.backend.finledger.inventory.repository.ItemRepository;
import com.backend.finledger.inventory.repository.WarehouseRepository;
import com.backend.finledger.inventory.service.StockService;
import com.backend.finledger.ledger.entity.Account;
import com.backend.finledger.ledger.entity.AccountType;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.ledger.service.PostingService;
import com.backend.finledger.sales.dto.InvoiceDto;
import com.backend.finledger.sales.dto.InvoiceLineRequest;
import com.backend.finledger.sales.dto.InvoiceRequest;
import com.backend.finledger.sales.entity.*;
import com.backend.finledger.sales.mapper.SalesMapper;
import com.backend.finledger.sales.repository.CustomerRepository;
import com.backend.finledger.sales.repository.DeliveryNoteRepository;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.sales.service.impl.InvoiceServiceImpl;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.tax.repository.TaxRateRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
class DeliveryNoteInvoiceClaimTest {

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
    @Mock private DeliveryNoteRepository deliveryNoteRepository;
    @Mock private QuotationRepository quotationRepository;

    private MockedStatic<CurrentUser> mockedCurrentUser;
    private InvoiceServiceImpl invoiceService;

    private Company company;
    private Customer customer;
    private Account incomeAccount;
    private Item item;

    @BeforeEach
    void setUp() {
        mockedCurrentUser = Mockito.mockStatic(CurrentUser.class);
        mockedCurrentUser.when(CurrentUser::getCompanyId).thenReturn(1L);
        mockedCurrentUser.when(CurrentUser::getUserId).thenReturn(10L);
        mockedCurrentUser.when(() -> CurrentUser.hasAuthority(anyString())).thenReturn(true);

        invoiceService = new InvoiceServiceImpl(
                invoiceRepository, customerRepository, taxRateRepository, accountRepository,
                companyRepository, postingService, numberSeriesService, new TaxCalculator(),
                salesMapper, itemRepository, warehouseRepository, stockService, mailService
        );
        invoiceService.setDeliveryNoteRepository(deliveryNoteRepository);

        company = new Company();
        company.setId(1L);
        company.setBaseCurrency("SAR");

        customer = new Customer();
        customer.setId(20L);
        customer.setCompanyId(1L);
        customer.setName("Acme Corp");
        customer.setCurrencyCode("SAR");
        customer.setPaymentTermsDays((short) 30);

        incomeAccount = new Account();
        incomeAccount.setId(400L);
        incomeAccount.setCompanyId(1L);
        incomeAccount.setCode("4100");
        incomeAccount.setAccountType(AccountType.INCOME);

        item = new Item();
        item.setId(30L);
        item.setCompanyId(1L);
        item.setName("Widget");
    }

    @AfterEach
    void tearDown() {
        mockedCurrentUser.close();
    }

    private DeliveryNote dispatchedDn() {
        DeliveryNote dn = new DeliveryNote();
        dn.setId(77L);
        dn.setCompanyId(1L);
        dn.setDeliveryNo("DLV-0077");
        dn.setCustomerId(20L);
        dn.setStatus(DeliveryNoteStatus.DISPATCHED);
        DeliveryNoteLine line = new DeliveryNoteLine();
        line.setLineNo((short) 1);
        line.setItemId(30L);
        line.setDescription("Widget");
        line.setQuantity(new BigDecimal("5"));
        dn.setLines(List.of(line));
        return dn;
    }

    private InvoiceRequest requestForDn(Long dnId, Long customerId, Long itemId, BigDecimal qty) {
        return new InvoiceRequest(
                InvoiceDocType.INVOICE,
                customerId,
                LocalDate.of(2026, 12, 19),
                null,
                "SAR",
                BigDecimal.ONE,
                "From DN",
                null,
                null,
                List.of(new InvoiceLineRequest((short) 1, itemId, "Widget", qty, new BigDecimal("100"), BigDecimal.ZERO, null, 400L, 5L, null)),
                null, null, null, null, null,
                dnId
        );
    }

    @Test
    void createInvoiceVerifiesAndAtomicallyClaimsDispatchedDeliveryNote() {
        DeliveryNote dn = dispatchedDn();
        when(customerRepository.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(customer));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(deliveryNoteRepository.findByCompanyIdAndIdForUpdate(1L, 77L)).thenReturn(Optional.of(dn));
        when(itemRepository.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(item));
        Warehouse wh = new Warehouse();
        wh.setId(5L);
        wh.setCompanyId(1L);
        when(warehouseRepository.findByCompanyIdAndId(1L, 5L)).thenReturn(Optional.of(wh));
        when(accountRepository.findByCompanyIdAndId(1L, 400L)).thenReturn(Optional.of(incomeAccount));
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(inv -> {
            Invoice i = inv.getArgument(0);
            i.setId(900L);
            return i;
        });
        when(deliveryNoteRepository.claimForInvoice(1L, 77L, 900L, DeliveryNoteStatus.DISPATCHED, DeliveryNoteStatus.INVOICED))
                .thenReturn(1);
        InvoiceDto mockDto = mock(InvoiceDto.class);
        when(mockDto.id()).thenReturn(900L);
        when(salesMapper.toInvoiceDto(any(Invoice.class))).thenReturn(mockDto);
        when(salesMapper.toInvoiceLineDtoList(any())).thenReturn(List.of());

        InvoiceDto dto = invoiceService.createInvoice(requestForDn(77L, 20L, 30L, new BigDecimal("5")));
        assertEquals(900L, dto.id());
        assertEquals(DeliveryNoteStatus.INVOICED, dn.getStatus());
        assertEquals(900L, dn.getInvoiceId());
        verify(deliveryNoteRepository).claimForInvoice(1L, 77L, 900L, DeliveryNoteStatus.DISPATCHED, DeliveryNoteStatus.INVOICED);
    }

    @Test
    void createInvoiceRejectsDraftDeliveryNote() {
        DeliveryNote dn = dispatchedDn();
        dn.setStatus(DeliveryNoteStatus.DRAFT);
        when(customerRepository.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(customer));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(deliveryNoteRepository.findByCompanyIdAndIdForUpdate(1L, 77L)).thenReturn(Optional.of(dn));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> invoiceService.createInvoice(requestForDn(77L, 20L, 30L, new BigDecimal("5"))));
        assertEquals("DELIVERY_NOTE_NOT_DISPATCHED", ex.getCode());
    }

    @Test
    void createInvoiceRejectsAlreadyInvoicedDeliveryNote() {
        DeliveryNote dn = dispatchedDn();
        dn.setStatus(DeliveryNoteStatus.INVOICED);
        dn.setInvoiceId(888L);
        when(customerRepository.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(customer));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(deliveryNoteRepository.findByCompanyIdAndIdForUpdate(1L, 77L)).thenReturn(Optional.of(dn));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> invoiceService.createInvoice(requestForDn(77L, 20L, 30L, new BigDecimal("5"))));
        assertEquals("DELIVERY_NOTE_ALREADY_INVOICED", ex.getCode());
    }

    @Test
    void createInvoiceRejectsWhenAtomicClaimLosesRace() {
        DeliveryNote dn = dispatchedDn();
        when(customerRepository.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(customer));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(deliveryNoteRepository.findByCompanyIdAndIdForUpdate(1L, 77L)).thenReturn(Optional.of(dn));
        when(itemRepository.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(item));
        Warehouse wh = new Warehouse();
        wh.setId(5L);
        wh.setCompanyId(1L);
        when(warehouseRepository.findByCompanyIdAndId(1L, 5L)).thenReturn(Optional.of(wh));
        when(accountRepository.findByCompanyIdAndId(1L, 400L)).thenReturn(Optional.of(incomeAccount));
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(inv -> {
            Invoice i = inv.getArgument(0);
            i.setId(900L);
            return i;
        });
        when(deliveryNoteRepository.claimForInvoice(1L, 77L, 900L, DeliveryNoteStatus.DISPATCHED, DeliveryNoteStatus.INVOICED))
                .thenReturn(0);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> invoiceService.createInvoice(requestForDn(77L, 20L, 30L, new BigDecimal("5"))));
        assertEquals("DELIVERY_NOTE_ALREADY_INVOICED", ex.getCode());
    }

    @Test
    void createInvoiceRejectsCustomerMismatch() {
        DeliveryNote dn = dispatchedDn();
        Customer other = new Customer();
        other.setId(21L);
        other.setCompanyId(1L);
        other.setCurrencyCode("SAR");

        when(customerRepository.findByCompanyIdAndId(1L, 21L)).thenReturn(Optional.of(other));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(deliveryNoteRepository.findByCompanyIdAndIdForUpdate(1L, 77L)).thenReturn(Optional.of(dn));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> invoiceService.createInvoice(requestForDn(77L, 21L, 30L, new BigDecimal("5"))));
        assertEquals("DELIVERY_NOTE_CUSTOMER_MISMATCH", ex.getCode());
    }

    @Test
    void createInvoiceRejectsMismatchedLineQuantityOrItem() {
        DeliveryNote dn = dispatchedDn();
        when(customerRepository.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(customer));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(deliveryNoteRepository.findByCompanyIdAndIdForUpdate(1L, 77L)).thenReturn(Optional.of(dn));

        BusinessException qtyEx = assertThrows(BusinessException.class,
                () -> invoiceService.createInvoice(requestForDn(77L, 20L, 30L, new BigDecimal("4"))));
        assertEquals("DELIVERY_NOTE_LINES_MISMATCH", qtyEx.getCode());

        BusinessException itemEx = assertThrows(BusinessException.class,
                () -> invoiceService.createInvoice(requestForDn(77L, 20L, 99L, new BigDecimal("5"))));
        assertEquals("DELIVERY_NOTE_LINES_MISMATCH", itemEx.getCode());
    }

    @Test
    void updateInvoiceRejectsLinkingDeliveryNoteToExistingInvoice() {
        Invoice existing = new Invoice();
        existing.setId(900L);
        existing.setCompanyId(1L);
        existing.setStatus(InvoiceStatus.DRAFT);
        existing.setCustomerId(20L);
        existing.setDeliveryNoteId(null);

        when(invoiceRepository.findByCompanyIdAndId(1L, 900L)).thenReturn(Optional.of(existing));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> invoiceService.updateInvoice(900L, requestForDn(77L, 20L, 30L, new BigDecimal("5"))));
        assertEquals("DELIVERY_NOTE_LINK_NOT_ALLOWED", ex.getCode());
    }
}
