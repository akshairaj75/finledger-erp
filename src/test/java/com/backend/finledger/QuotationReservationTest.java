package com.backend.finledger;

import com.backend.finledger.common.BusinessException;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.crm.entity.Quotation;
import com.backend.finledger.crm.entity.QuotationLine;
import com.backend.finledger.crm.entity.QuotationStatus;
import com.backend.finledger.crm.repository.OpportunityRepository;
import com.backend.finledger.crm.repository.QuotationRepository;
import com.backend.finledger.crm.service.impl.QuotationServiceImpl;
import com.backend.finledger.inventory.entity.CostingMethod;
import com.backend.finledger.inventory.entity.Item;
import com.backend.finledger.inventory.entity.ItemType;
import com.backend.finledger.inventory.entity.MovementType;
import com.backend.finledger.inventory.entity.StockBalance;
import com.backend.finledger.inventory.entity.StockMovement;
import com.backend.finledger.inventory.entity.StockSourceType;
import com.backend.finledger.inventory.entity.Warehouse;
import com.backend.finledger.inventory.repository.ItemRepository;
import com.backend.finledger.inventory.repository.StockBalanceRepository;
import com.backend.finledger.inventory.repository.StockMovementRepository;
import com.backend.finledger.inventory.repository.WarehouseRepository;
import com.backend.finledger.inventory.service.CostingService;
import com.backend.finledger.inventory.service.impl.StockServiceImpl;
import com.backend.finledger.ledger.entity.Account;
import com.backend.finledger.ledger.entity.AccountType;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.sales.dto.InvoiceDto;
import com.backend.finledger.sales.dto.InvoiceRequest;
import com.backend.finledger.sales.repository.CustomerRepository;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.sales.service.InvoiceService;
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
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class QuotationReservationTest {

    @Mock private StockBalanceRepository stockBalanceRepository;
    @Mock private StockMovementRepository stockMovementRepository;
    @Mock private CostingService costingService;
    @Mock private ItemRepository itemRepository;
    @Mock private WarehouseRepository warehouseRepository;
    @Mock private CompanyRepository companyRepository;
    @Mock private QuotationRepository quotationRepository;
    @Mock private OpportunityRepository opportunityRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private AccountRepository accountRepository;
    @Mock private InvoiceRepository invoiceRepository;
    @Mock private InvoiceService invoiceService;

    private StockServiceImpl stockService;
    private QuotationServiceImpl quotationService;

    @BeforeEach
    void setUp() {
        UserPrincipal principal = new UserPrincipal(1L, 1L, "admin@test.com", "pw", "Admin", true, Set.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        stockService = new StockServiceImpl(
                stockBalanceRepository, stockMovementRepository, itemRepository,
                warehouseRepository, costingService, companyRepository);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void issueStockBlocksSellingReservedStockToAnotherParty() {
        Item item = new Item();
        item.setId(10L);
        item.setCompanyId(1L);
        item.setSku("SKU-10");
        item.setItemType(ItemType.INVENTORY);
        item.setCostingMethod(CostingMethod.WEIGHTED_AVERAGE);

        Warehouse wh = new Warehouse();
        wh.setId(5L);
        wh.setCompanyId(1L);
        wh.setCode("WH-MAIN");

        Company company = new Company();
        company.setId(1L);
        company.setAllowNegativeStock(false);

        StockBalance balance = new StockBalance(10L, 5L);
        balance.setQtyOnHand(new BigDecimal("5.0000"));
        balance.setQtyReserved(new BigDecimal("4.0000"));
        balance.setAvgCost(new BigDecimal("100.0000"));
        balance.setStockValue(new BigDecimal("500.00"));

        when(itemRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(item));
        when(warehouseRepository.findByCompanyIdAndId(1L, 5L)).thenReturn(Optional.of(wh));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(stockBalanceRepository.findByItemIdAndWarehouseIdWithLock(10L, 5L)).thenReturn(Optional.of(balance));

        BusinessException ex = assertThrows(BusinessException.class, () ->
                stockService.issueStock(1L, 10L, 5L, new BigDecimal("2"), MovementType.SALE,
                        StockSourceType.INVOICE, 99L, 1L, null));
        assertEquals("INSUFFICIENT_STOCK", ex.getCode());
    }

    @Test
    void issueStockConsumesReservedQuantityWhenConvertedFromQuotation() {
        Item item = new Item();
        item.setId(10L);
        item.setCompanyId(1L);
        item.setSku("SKU-10");
        item.setItemType(ItemType.INVENTORY);
        item.setCostingMethod(CostingMethod.WEIGHTED_AVERAGE);

        Warehouse wh = new Warehouse();
        wh.setId(5L);
        wh.setCompanyId(1L);
        wh.setCode("WH-MAIN");

        Company company = new Company();
        company.setId(1L);
        company.setAllowNegativeStock(false);

        StockBalance balance = new StockBalance(10L, 5L);
        balance.setQtyOnHand(new BigDecimal("5.0000"));
        balance.setQtyReserved(new BigDecimal("4.0000"));
        balance.setAvgCost(new BigDecimal("100.0000"));
        balance.setStockValue(new BigDecimal("500.00"));

        when(itemRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(item));
        when(warehouseRepository.findByCompanyIdAndId(1L, 5L)).thenReturn(Optional.of(wh));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(stockBalanceRepository.findByItemIdAndWarehouseIdWithLock(10L, 5L)).thenReturn(Optional.of(balance));
        when(stockMovementRepository.save(any(StockMovement.class))).thenAnswer(inv -> inv.getArgument(0));

        stockService.issueStock(1L, 10L, 5L, new BigDecimal("4"), MovementType.SALE,
                StockSourceType.INVOICE, 99L, 1L, null, new BigDecimal("4"));

        assertEquals(0, balance.getQtyOnHand().compareTo(new BigDecimal("1.0000")));
        assertEquals(0, balance.getQtyReserved().compareTo(BigDecimal.ZERO));
    }

    @Test
    void convertToInvoicePassesNullDueDateAndExchangeRateAndKeepsReservation() {
        quotationService = new QuotationServiceImpl(
                quotationRepository, null, opportunityRepository, customerRepository,
                null, null, accountRepository, itemRepository, warehouseRepository,
                stockBalanceRepository, companyRepository, null, null, invoiceService,
                invoiceRepository, null, null);

        Quotation quote = new Quotation();
        quote.setId(50L);
        quote.setCompanyId(1L);
        quote.setQuotationNo("QT-0050");
        quote.setCustomerId(20L);
        quote.setCurrencyCode("SAR");
        quote.setStatus(QuotationStatus.ACCEPTED);

        QuotationLine ql = new QuotationLine();
        ql.setLineNo((short) 1);
        ql.setItemId(10L);
        ql.setDescription("Air Purifier");
        ql.setQuantity(new BigDecimal("2"));
        ql.setUnitPrice(new BigDecimal("500"));
        quote.getLines().add(ql);

        Warehouse wh = new Warehouse();
        wh.setId(5L);
        wh.setCompanyId(1L);
        wh.setIsDefault(true);

        Account incomeAcc = new Account();
        incomeAcc.setId(41L);
        incomeAcc.setAccountType(AccountType.INCOME);

        Item item = new Item();
        item.setId(10L);
        item.setCompanyId(1L);
        item.setIncomeAccountId(41L);

        InvoiceDto mockDto = mock(InvoiceDto.class);
        when(mockDto.id()).thenReturn(88L);
        when(mockDto.invoiceNo()).thenReturn("INV-0088");

        when(quotationRepository.findByCompanyIdAndId(1L, 50L)).thenReturn(Optional.of(quote));
        when(warehouseRepository.findFirstByCompanyIdAndIsDefaultTrue(1L)).thenReturn(Optional.of(wh));
        when(accountRepository.findByCompanyIdAndCode(1L, "4100")).thenReturn(Optional.of(incomeAcc));
        when(itemRepository.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(item));
        when(invoiceService.createInvoice(any(InvoiceRequest.class))).thenReturn(mockDto);

        quotationService.convertToInvoice(50L);

        ArgumentCaptor<InvoiceRequest> captor = ArgumentCaptor.forClass(InvoiceRequest.class);
        verify(invoiceService).createInvoice(captor.capture());
        InvoiceRequest req = captor.getValue();
        assertNull(req.dueDate(), "dueDate should be null so InvoiceService uses customer paymentTermsDays");
        assertNull(req.exchangeRate(), "exchangeRate should be null so InvoiceService resolves FX rate");
        verify(stockBalanceRepository, never()).findByItemIdAndWarehouseIdWithLock(any(), any());
        assertEquals(QuotationStatus.INVOICED, quote.getStatus());
        assertEquals(88L, quote.getInvoiceId());
    }
}
