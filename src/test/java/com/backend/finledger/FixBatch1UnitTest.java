package com.backend.finledger;

import com.backend.finledger.common.BusinessException;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.expense.repository.ExpenseRepository;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.ledger.repository.JournalEntryRepository;
import com.backend.finledger.purchases.repository.BillRepository;
import com.backend.finledger.report.dto.VatReturnReportDto;
import com.backend.finledger.report.service.impl.ReportServiceImpl;
import com.backend.finledger.sales.entity.Customer;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceDocType;
import com.backend.finledger.sales.entity.InvoiceLine;
import com.backend.finledger.sales.entity.InvoiceStatus;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.sales.service.impl.InvoiceServiceImpl;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.security.UserPrincipal;
import com.backend.finledger.tax.entity.TaxRate;
import com.backend.finledger.tax.entity.TaxType;
import com.backend.finledger.tax.repository.TaxRateRepository;
import com.backend.finledger.zatca.config.ZatcaProperties;
import com.backend.finledger.zatca.csr.ZatcaCsrService;
import com.backend.finledger.zatca.entity.ZatcaConfig;
import com.backend.finledger.zatca.entity.ZatcaEnvironment;
import com.backend.finledger.zatca.entity.ZatcaStatus;
import com.backend.finledger.zatca.xml.ZatcaUblXmlBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class FixBatch1UnitTest {

    @BeforeEach
    void setUpSecurityContext() {
        UserPrincipal principal = new UserPrincipal(1L, 1L, "admin@test.com", "pw", "ADMIN", true, Set.of("INVOICE_VOID", "REPORT_VIEW"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void voidInvoiceBlocksClearedReportedAndWarningZatcaInvoices() {
        InvoiceRepository invoiceRepo = mock(InvoiceRepository.class);
        InvoiceServiceImpl service = new InvoiceServiceImpl(
                invoiceRepo, null, null, null, null, null, null, null, null, null, null, null, null);

        for (ZatcaStatus blockedStatus : List.of(ZatcaStatus.CLEARED, ZatcaStatus.REPORTED, ZatcaStatus.WARNING)) {
            Invoice inv = new Invoice();
            inv.setId(42L);
            inv.setCompanyId(1L);
            inv.setStatus(InvoiceStatus.SENT);
            inv.setZatcaStatus(blockedStatus);
            when(invoiceRepo.findByCompanyIdAndId(1L, 42L)).thenReturn(Optional.of(inv));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.voidInvoice(42L, "mistake"));
            assertEquals("ZATCA_VOID_FORBIDDEN", ex.getCode());
        }
    }

    @Test
    void vatReturnUsesNetTaxableBaseNotVatInclusiveLineTotal() {
        AccountRepository accountRepo = mock(AccountRepository.class);
        JournalEntryRepository jeRepo = mock(JournalEntryRepository.class);
        InvoiceRepository invoiceRepo = mock(InvoiceRepository.class);
        BillRepository billRepo = mock(BillRepository.class);
        TaxRateRepository taxRateRepo = mock(TaxRateRepository.class);
        ExpenseRepository expenseRepo = mock(ExpenseRepository.class);

        ReportServiceImpl reportService = new ReportServiceImpl(
                accountRepo, null, jeRepo, null, null, null, null, null,
                null, null, null, expenseRepo, null, null, null, invoiceRepo, billRepo);
        ReflectionTestUtils.setField(reportService, "taxRateRepository", taxRateRepo);

        TaxRate vat15 = new TaxRate(1L, "VAT15", "KSA Standard 15%", new BigDecimal("15.00"), TaxType.STANDARD);
        vat15.setId(10L);
        when(taxRateRepo.findByCompanyId(1L)).thenReturn(List.of(vat15));

        Invoice inv = new Invoice();
        inv.setCompanyId(1L);
        inv.setDocType(InvoiceDocType.INVOICE);
        inv.setStatus(InvoiceStatus.SENT);
        inv.setExchangeRate(BigDecimal.ONE);
        inv.setSubtotal(new BigDecimal("1000.00"));
        inv.setTaxTotal(new BigDecimal("150.00"));
        inv.setTotal(new BigDecimal("1150.00"));

        InvoiceLine line = new InvoiceLine();
        line.setTaxRateId(10L);
        line.setTaxAmount(new BigDecimal("150.00"));
        line.setLineTotal(new BigDecimal("1150.00")); // VAT-inclusive
        inv.setLines(List.of(line));

        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 12, 31);
        when(invoiceRepo.findPostedInvoicesBetween(1L, from, to)).thenReturn(List.of(inv));
        when(billRepo.findPostedBillsBetween(1L, from, to)).thenReturn(List.of());
        when(expenseRepo.findByCompanyIdAndExpenseDateBetween(1L, from, to)).thenReturn(List.of());

        VatReturnReportDto dto = reportService.getVatReturnReport(from, to);

        assertEquals(0, new BigDecimal("1000.00").compareTo(dto.standardRatedSalesAmount()),
                "Standard sales taxable base must exclude VAT");
        assertEquals(0, new BigDecimal("150.00").compareTo(dto.standardRatedSalesVat()));
        verify(expenseRepo).findByCompanyIdAndExpenseDateBetween(eq(1L), eq(from), eq(to));
        verify(expenseRepo, never()).searchExpenses(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void ublXmlBuilderHandlesZeroAndTenPercentDiscountReconcilingBrCo10() throws Exception {
        ZatcaUblXmlBuilder builder = new ZatcaUblXmlBuilder();
        Company company = validCompany();
        Customer buyer = validB2bCustomer();
        TaxRate vat15 = new TaxRate(1L, "VAT15", "Standard 15%", new BigDecimal("15.00"), TaxType.STANDARD);
        vat15.setId(1L);

        // 1) 0% discount: no cac:AllowanceCharge emitted
        Invoice inv0 = new Invoice();
        inv0.setInvoiceNo("INV-ZERO-DISC");
        inv0.setDocType(InvoiceDocType.INVOICE);
        inv0.setInvoiceDate(LocalDate.of(2026, 12, 23));
        inv0.setCurrencyCode("SAR");
        inv0.setSubtotal(new BigDecimal("100.00"));
        inv0.setDiscountTotal(BigDecimal.ZERO);
        inv0.setTaxTotal(new BigDecimal("15.00"));
        inv0.setTotal(new BigDecimal("115.00"));

        InvoiceLine line0 = new InvoiceLine();
        line0.setLineNo((short) 1);
        line0.setDescription("Zero Discount Item");
        line0.setQuantity(BigDecimal.ONE);
        line0.setUnitPrice(new BigDecimal("100.00"));
        line0.setDiscountPct(BigDecimal.ZERO);
        line0.setTaxRateId(1L);
        line0.setTaxAmount(new BigDecimal("15.00"));
        line0.setLineTotal(new BigDecimal("115.00"));
        inv0.setLines(List.of(line0));

        String xml0 = builder.buildInvoiceXml(inv0, company, buyer, Map.of(1L, vat15), 1L, ZatcaConfig.INITIAL_PIH);
        assertFalse(xml0.contains("cac:AllowanceCharge"), "Must not emit AllowanceCharge when discount is zero");
        Document doc0 = parse(xml0);
        assertBrCo10Reconciles(doc0, new BigDecimal("100.00"), new BigDecimal("115.00"));

        // 2) 10% discount: emits line-level cac:AllowanceCharge and satisfies BR-CO-10 / BR-CO-13 / BR-CO-15
        Invoice inv10 = new Invoice();
        inv10.setInvoiceNo("INV-TEN-DISC");
        inv10.setDocType(InvoiceDocType.INVOICE);
        inv10.setInvoiceDate(LocalDate.of(2026, 12, 23));
        inv10.setCurrencyCode("SAR");
        inv10.setSubtotal(new BigDecimal("100.00"));
        inv10.setDiscountTotal(new BigDecimal("10.00"));
        inv10.setTaxTotal(new BigDecimal("13.50"));
        inv10.setTotal(new BigDecimal("103.50"));

        InvoiceLine line10 = new InvoiceLine();
        line10.setLineNo((short) 1);
        line10.setDescription("Discounted Item");
        line10.setQuantity(BigDecimal.ONE);
        line10.setUnitPrice(new BigDecimal("100.00"));
        line10.setDiscountPct(new BigDecimal("10.00"));
        line10.setTaxRateId(1L);
        line10.setTaxAmount(new BigDecimal("13.50"));
        line10.setLineTotal(new BigDecimal("103.50"));
        inv10.setLines(List.of(line10));

        String xml10 = builder.buildInvoiceXml(inv10, company, buyer, Map.of(1L, vat15), 2L, ZatcaConfig.INITIAL_PIH);
        assertTrue(xml10.contains("cac:AllowanceCharge"));
        assertTrue(xml10.contains("<cbc:ChargeIndicator>false</cbc:ChargeIndicator>"));
        assertTrue(xml10.contains("<cbc:Amount currencyID=\"SAR\">10.00</cbc:Amount>"));
        Document doc10 = parse(xml10);
        assertBrCo10Reconciles(doc10, new BigDecimal("90.00"), new BigDecimal("103.50"));
    }

    @Test
    void missingSellerOrBuyerFieldsFailValidationWithoutSandboxFallbacks() {
        ZatcaCsrService csrService = new ZatcaCsrService();
        Company blankCompany = new Company();
        blankCompany.setLegalName("Empty Co");
        BusinessException sellerEx = assertThrows(BusinessException.class,
                () -> csrService.generateCsr(blankCompany, ZatcaEnvironment.SANDBOX));
        assertEquals("ZATCA_SELLER_TRN_INVALID", sellerEx.getCode());

        ZatcaUblXmlBuilder builder = new ZatcaUblXmlBuilder();
        Company company = validCompany();
        Customer badBuyer = new Customer();
        badBuyer.setName("B2B Without Address");
        badBuyer.setTrn("311111111111113");

        Invoice inv = new Invoice();
        inv.setInvoiceNo("INV-FAIL-1");
        inv.setDocType(InvoiceDocType.INVOICE);
        inv.setInvoiceDate(LocalDate.of(2026, 12, 23));
        inv.setCurrencyCode("SAR");
        inv.setLines(List.of());

        BusinessException buyerEx = assertThrows(BusinessException.class,
                () -> builder.buildInvoiceXml(inv, company, badBuyer, Map.of(), 1L, ZatcaConfig.INITIAL_PIH));
        assertEquals("ZATCA_BUYER_ADDRESS_REQUIRED", buyerEx.getCode());
    }

    @Test
    void zatcaPropertiesFailsFastWithPlaceholderKeyInProduction() {
        ZatcaProperties props = new ZatcaProperties();
        props.setEnvironment(ZatcaEnvironment.PRODUCTION);
        assertThrows(IllegalStateException.class, props::validateEncryptionKey);

        props.setEncryptionKey("a-real-strong-production-secret-key-32b");
        assertDoesNotThrow(props::validateEncryptionKey);
    }

    private static Company validCompany() {
        Company c = new Company();
        c.setCode("RYD01");
        c.setLegalName("FinLedger Trading LLC");
        c.setTrn("300000000000003");
        c.setCrNumber("1010010000");
        c.setStreetName("King Fahd Rd");
        c.setBuildingNumber("1234");
        c.setDistrict("Olaya");
        c.setCity("Riyadh");
        c.setPostalCode("12345");
        c.setCountryCode("SA");
        return c;
    }

    private static Customer validB2bCustomer() {
        Customer c = new Customer();
        c.setName("Buyer LLC");
        c.setTrn("311111111111113");
        c.setStreetName("King Abdullah Rd");
        c.setBuildingNumber("4321");
        c.setDistrict("Al Muruj");
        c.setCity("Riyadh");
        c.setPostalCode("12281");
        c.setCountryCode("SA");
        return c;
    }

    private static Document parse(String xml) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        return dbf.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
    }

    private static void assertBrCo10Reconciles(Document doc, BigDecimal expectedNet, BigDecimal expectedGross) {
        NodeList lines = doc.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CAC, "InvoiceLine");
        BigDecimal sumLineExt = BigDecimal.ZERO;
        for (int i = 0; i < lines.getLength(); i++) {
            Element line = (Element) lines.item(i);
            String val = line.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CBC, "LineExtensionAmount")
                    .item(0).getTextContent();
            sumLineExt = sumLineExt.add(new BigDecimal(val));
        }
        Element monetary = (Element) doc.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CAC, "LegalMonetaryTotal").item(0);
        BigDecimal docLineExt = new BigDecimal(monetary.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CBC, "LineExtensionAmount")
                .item(0).getTextContent());
        BigDecimal taxExcl = new BigDecimal(monetary.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CBC, "TaxExclusiveAmount")
                .item(0).getTextContent());
        BigDecimal taxIncl = new BigDecimal(monetary.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CBC, "TaxInclusiveAmount")
                .item(0).getTextContent());

        assertEquals(0, sumLineExt.compareTo(docLineExt), "BR-CO-10: sum(InvoiceLine.LineExtensionAmount) == LegalMonetaryTotal.LineExtensionAmount");
        assertEquals(0, expectedNet.compareTo(docLineExt));
        assertEquals(0, expectedNet.compareTo(taxExcl));
        assertEquals(0, expectedGross.compareTo(taxIncl));
    }
}
