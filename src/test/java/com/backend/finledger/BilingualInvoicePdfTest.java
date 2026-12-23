package com.backend.finledger;

import com.backend.finledger.common.NumberSeriesService;
import com.backend.finledger.common.mail.MailService;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.inventory.dto.ItemRequest;
import com.backend.finledger.inventory.entity.Item;
import com.backend.finledger.inventory.entity.ItemType;
import com.backend.finledger.inventory.repository.ItemRepository;
import com.backend.finledger.inventory.repository.WarehouseRepository;
import com.backend.finledger.inventory.service.StockService;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.ledger.service.PostingService;
import com.backend.finledger.sales.entity.*;
import com.backend.finledger.sales.mapper.SalesMapper;
import com.backend.finledger.sales.repository.CustomerRepository;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.sales.service.impl.InvoiceServiceImpl;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.tax.repository.TaxRateRepository;
import com.backend.finledger.tax.service.TaxCalculator;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BilingualInvoicePdfTest {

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

    private MockedStatic<CurrentUser> mockedCurrentUser;
    private InvoiceServiceImpl invoiceService;

    @BeforeEach
    void setUp() {
        mockedCurrentUser = Mockito.mockStatic(CurrentUser.class);
        mockedCurrentUser.when(CurrentUser::getCompanyId).thenReturn(1L);
        invoiceService = new InvoiceServiceImpl(
                invoiceRepository, customerRepository, taxRateRepository, accountRepository,
                companyRepository, postingService, numberSeriesService, new TaxCalculator(),
                salesMapper, itemRepository, warehouseRepository, stockService, mailService
        );
    }

    @AfterEach
    void tearDown() {
        mockedCurrentUser.close();
    }

    @Test
    void itemRequestRequiresNameAr() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        ItemRequest invalid = new ItemRequest(
                "SKU-1", null, "Laptop", "   ", null, ItemType.INVENTORY,
                "PCS", null, BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO,
                null, null, null, null, null, true);
        var violations = validator.validate(invalid);
        assertTrue(violations.stream().anyMatch(v -> "nameAr".equals(v.getPropertyPath().toString())));
    }

    @Test
    void generateInvoicePdfRendersBilingualEnglishAndArabicSuccessfully() {
        Company company = new Company();
        company.setId(1L);
        company.setLegalName("Saudi Trading Co.");
        company.setLegalNameAr("شركة التجارة السعودية");
        company.setAddress("Olaya District, Riyadh, Saudi Arabia");
        company.setAddressAr("حي العليا، الرياض، المملكة العربية السعودية");
        company.setEmail("info@sauditrading.sa");
        company.setPhone("+966 11 000 0000");
        company.setTrn("300000000000003");
        company.setBaseCurrency("SAR");

        Customer customer = new Customer();
        customer.setId(20L);
        customer.setCompanyId(1L);
        customer.setCode("CUST-01");
        customer.setName("Acme Buyer");
        customer.setTrn("311111111111113");

        Item item = new Item();
        item.setId(30L);
        item.setCompanyId(1L);
        item.setName("Dell Laptop");
        item.setNameAr("لابتوب ديل");

        Invoice invoice = new Invoice();
        invoice.setId(100L);
        invoice.setCompanyId(1L);
        invoice.setInvoiceNo("INV-2026-0001");
        invoice.setDocType(InvoiceDocType.INVOICE);
        invoice.setZatcaInvoiceType(ZatcaInvoiceType.STANDARD);
        invoice.setCustomerId(20L);
        invoice.setInvoiceDate(LocalDate.of(2026, 12, 21));
        invoice.setDueDate(LocalDate.of(2027, 1, 20));
        invoice.setCurrencyCode("SAR");
        invoice.setStatus(InvoiceStatus.SENT);
        invoice.setSubtotal(new BigDecimal("1000.00"));
        invoice.setTaxTotal(new BigDecimal("150.00"));
        invoice.setTotal(new BigDecimal("1150.00"));
        invoice.setAmountPaid(BigDecimal.ZERO);
        invoice.setBalanceDue(new BigDecimal("1150.00"));

        InvoiceLine line = new InvoiceLine();
        line.setLineNo((short) 1);
        line.setItemId(30L);
        line.setDescription("Dell Laptop");
        line.setQuantity(new BigDecimal("1"));
        line.setUnitPrice(new BigDecimal("1000.00"));
        line.setDiscountPct(BigDecimal.ZERO);
        line.setTaxAmount(new BigDecimal("150.00"));
        line.setLineTotal(new BigDecimal("1150.00"));
        invoice.addLine(line);

        when(invoiceRepository.findByCompanyIdAndId(1L, 100L)).thenReturn(Optional.of(invoice));
        when(customerRepository.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(customer));
        when(companyRepository.findById(1L)).thenReturn(Optional.of(company));
        when(itemRepository.findByCompanyIdAndId(1L, 30L)).thenReturn(Optional.of(item));

        byte[] pdf = invoiceService.generateInvoicePdf(100L);
        assertNotNull(pdf);
        assertTrue(pdf.length > 1000);
        String header = new String(pdf, 0, 5, StandardCharsets.US_ASCII);
        assertEquals("%PDF-", header);
    }

    @Test
    void convertsAmountsToWordsWithHalalas() {
        assertEquals(
                "Eight Thousand Nine Hundred Seventy Saudi Riyals and Zero Halalas Only",
                com.backend.finledger.common.pdf.AmountInWords.toWords(new BigDecimal("8970.00"), "SAR")
        );
        assertEquals(
                "One Hundred Twenty Three Saudi Riyals and Forty Five Halalas Only",
                com.backend.finledger.common.pdf.AmountInWords.toWords(new BigDecimal("123.45"), "SAR")
        );
        assertEquals(
                "One Saudi Riyal and One Halala Only",
                com.backend.finledger.common.pdf.AmountInWords.toWords(new BigDecimal("1.01"), "SAR")
        );
        assertEquals(
                "ثمانية آلاف وتسعمئة وسبعون ريالاً سعودياً وصفر هللة فقط لا غير",
                com.backend.finledger.common.pdf.AmountInWords.toArabicWords(new BigDecimal("8970.00"), "SAR")
        );
        assertEquals(
                "مئة وثلاثة وعشرون ريالاً سعودياً وخمس وأربعون هللةً فقط لا غير",
                com.backend.finledger.common.pdf.AmountInWords.toArabicWords(new BigDecimal("123.45"), "SAR")
        );
        assertEquals(
                "ريال سعودي واحد وهللة واحدة فقط لا غير",
                com.backend.finledger.common.pdf.AmountInWords.toArabicWords(new BigDecimal("1.01"), "SAR")
        );
    }
}
