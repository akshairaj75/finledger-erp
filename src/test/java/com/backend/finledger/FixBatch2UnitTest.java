package com.backend.finledger;

import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.NumberSeriesService;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.crm.dto.QuotationLineRequest;
import com.backend.finledger.crm.dto.QuotationRequest;
import com.backend.finledger.crm.repository.LeadRepository;
import com.backend.finledger.crm.repository.OpportunityRepository;
import com.backend.finledger.crm.repository.QuotationLineRepository;
import com.backend.finledger.crm.repository.QuotationRepository;
import com.backend.finledger.crm.service.impl.QuotationServiceImpl;
import com.backend.finledger.inventory.entity.Item;
import com.backend.finledger.inventory.repository.ItemRepository;
import com.backend.finledger.purchases.dto.BillLineRequest;
import com.backend.finledger.purchases.dto.BillRequest;
import com.backend.finledger.purchases.entity.Bill;
import com.backend.finledger.purchases.entity.BillDocType;
import com.backend.finledger.purchases.entity.BillLine;
import com.backend.finledger.purchases.entity.BillStatus;
import com.backend.finledger.purchases.entity.Vendor;
import com.backend.finledger.purchases.repository.BillRepository;
import com.backend.finledger.purchases.repository.VendorRepository;
import com.backend.finledger.purchases.service.impl.BillServiceImpl;
import com.backend.finledger.sales.dto.InvoiceLineRequest;
import com.backend.finledger.sales.dto.InvoiceRequest;
import com.backend.finledger.sales.entity.Customer;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceDocType;
import com.backend.finledger.sales.entity.InvoiceLine;
import com.backend.finledger.sales.entity.InvoiceStatus;
import com.backend.finledger.sales.repository.CustomerRepository;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.sales.service.impl.InvoiceServiceImpl;
import com.backend.finledger.security.UserPrincipal;
import com.backend.finledger.tax.entity.TaxRate;
import com.backend.finledger.tax.entity.TaxType;
import com.backend.finledger.tax.repository.TaxRateRepository;
import com.backend.finledger.tax.service.TaxCalculator;
import com.backend.finledger.zatca.client.ZatcaApiClient;
import com.backend.finledger.zatca.crypto.ZatcaCryptoUtil;
import com.backend.finledger.zatca.csr.ZatcaCsrService;
import com.backend.finledger.zatca.entity.ZatcaConfig;
import com.backend.finledger.zatca.entity.ZatcaEnvironment;
import com.backend.finledger.zatca.entity.ZatcaStatus;
import com.backend.finledger.zatca.qr.ZatcaTlvQrGenerator;
import com.backend.finledger.zatca.repository.ZatcaConfigRepository;
import com.backend.finledger.zatca.service.ZatcaInvoiceSubmissionService;
import com.backend.finledger.zatca.signing.ZatcaXmlSigner;
import com.backend.finledger.zatca.xml.ZatcaUblXmlBuilder;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class FixBatch2UnitTest {

    @BeforeEach
    void setUpAuth() {
        UserPrincipal principal = new UserPrincipal(
                1L, 1L, "admin@test.com", "pw", "ADMIN", true,
                Set.of("INVOICE_CREATE", "INVOICE_SEND", "BILL_CREATE", "BILL_APPROVE", "QUOTATION_CREATE"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void creditNoteRejectsUnlinkedLinePriceOverOriginalAndCumulativeTotalOverOriginal() {
        InvoiceRepository invoiceRepo = mock(InvoiceRepository.class);
        CustomerRepository customerRepo = mock(CustomerRepository.class);
        CompanyRepository companyRepo = mock(CompanyRepository.class);
        NumberSeriesService numberSeries = mock(NumberSeriesService.class);

        InvoiceServiceImpl service = new InvoiceServiceImpl(
                invoiceRepo, customerRepo, null, null, companyRepo, null,
                numberSeries, new TaxCalculator(), null, null, null, null, null);

        Company company = validCompany();
        company.setId(1L);
        company.setBaseCurrency("SAR");
        Customer customer = validB2bCustomer();
        customer.setId(10L);

        Invoice orig = new Invoice();
        orig.setId(100L);
        orig.setCompanyId(1L);
        orig.setInvoiceNo("INV-2026-0001");
        orig.setDocType(InvoiceDocType.INVOICE);
        orig.setStatus(InvoiceStatus.SENT);
        orig.setCustomerId(10L);
        orig.setCurrencyCode("SAR");
        orig.setExchangeRate(BigDecimal.ONE);
        orig.setTotal(new BigDecimal("115.00"));

        InvoiceLine origLine = new InvoiceLine();
        origLine.setId(200L);
        origLine.setDescription("Original Item");
        origLine.setQuantity(new BigDecimal("2"));
        origLine.setUnitPrice(new BigDecimal("100.00"));
        orig.setLines(List.of(origLine));

        when(companyRepo.findById(1L)).thenReturn(Optional.of(company));
        when(customerRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(customer));
        when(invoiceRepo.findByCompanyIdAndId(1L, 100L)).thenReturn(Optional.of(orig));
        when(invoiceRepo.sumCreditedQuantitiesByOriginalLine(1L, 100L, null)).thenReturn(List.of());

        // 1) Unlinked line rejected
        InvoiceRequest unlinkedReq = new InvoiceRequest(
                InvoiceDocType.CREDIT_NOTE, 10L, LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 23),
                "SAR", BigDecimal.ONE, null, null, null,
                List.of(new InvoiceLineRequest((short) 1, null, "Freeform line", BigDecimal.ONE,
                        new BigDecimal("50.00"), BigDecimal.ZERO, null, 1L, null, null, null)),
                false, null, 100L, "Return", false);
        BusinessException unlinkedEx = assertThrows(BusinessException.class, () -> service.createInvoice(unlinkedReq));
        assertEquals("ORIGINAL_LINE_REQUIRED", unlinkedEx.getCode());

        // 2) Unit price > original unit price rejected
        InvoiceRequest overpricedReq = new InvoiceRequest(
                InvoiceDocType.CREDIT_NOTE, 10L, LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 23),
                "SAR", BigDecimal.ONE, null, null, null,
                List.of(new InvoiceLineRequest((short) 1, null, "Overpriced return", BigDecimal.ONE,
                        new BigDecimal("150.00"), BigDecimal.ZERO, null, 1L, null, null, 200L)),
                false, null, 100L, "Return", false);
        BusinessException priceEx = assertThrows(BusinessException.class, () -> service.createInvoice(overpricedReq));
        assertEquals("CREDIT_PRICE_EXCEEDS_ORIGINAL", priceEx.getCode());

        // 3) Cumulative credited total exceeding original invoice total rejected on posting
        Invoice cn = new Invoice();
        cn.setId(300L);
        cn.setCompanyId(1L);
        cn.setDocType(InvoiceDocType.CREDIT_NOTE);
        cn.setStatus(InvoiceStatus.DRAFT);
        cn.setCustomerId(10L);
        cn.setOriginalInvoiceId(100L);
        cn.setTotal(new BigDecimal("100.00"));
        InvoiceLine cnLine = new InvoiceLine();
        cnLine.setOriginalInvoiceLineId(200L);
        cnLine.setDescription("Return");
        cnLine.setQuantity(BigDecimal.ONE);
        cnLine.setUnitPrice(new BigDecimal("100.00"));
        cn.setLines(List.of(cnLine));

        when(invoiceRepo.sumCreditedQuantitiesByOriginalLine(1L, 100L, 300L)).thenReturn(List.of());
        when(invoiceRepo.sumCreditedAmountByOriginalInvoice(1L, 100L, 300L)).thenReturn(new BigDecimal("50.00"));
        BusinessException capEx = assertThrows(BusinessException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "validateCreditQuantitiesForPosting", 1L, cn));
        assertEquals("CREDIT_AMOUNT_EXCEEDS_ORIGINAL", capEx.getCode());
    }

    @Test
    void debitNoteRejectsUnlinkedLinePriceOverOriginalAndCumulativeTotalOverOriginal() {
        BillRepository billRepo = mock(BillRepository.class);
        VendorRepository vendorRepo = mock(VendorRepository.class);
        CompanyRepository companyRepo = mock(CompanyRepository.class);

        BillServiceImpl service = new BillServiceImpl(
                billRepo, vendorRepo, null, null, companyRepo, null,
                null, new TaxCalculator(), null, null, null, null);

        Company company = validCompany();
        company.setId(1L);
        company.setBaseCurrency("SAR");
        Vendor vendor = new Vendor();
        vendor.setId(20L);
        vendor.setCompanyId(1L);
        vendor.setName("Vendor A");

        Bill orig = new Bill();
        orig.setId(500L);
        orig.setCompanyId(1L);
        orig.setBillNo("BILL-2026-0001");
        orig.setDocType(BillDocType.BILL);
        orig.setStatus(BillStatus.APPROVED);
        orig.setVendorId(20L);
        orig.setCurrencyCode("SAR");
        orig.setExchangeRate(BigDecimal.ONE);
        orig.setTotal(new BigDecimal("115.00"));

        BillLine origLine = new BillLine();
        origLine.setId(600L);
        origLine.setDescription("Purchased Item");
        origLine.setQuantity(new BigDecimal("2"));
        origLine.setUnitPrice(new BigDecimal("100.00"));
        orig.setLines(List.of(origLine));

        when(companyRepo.findById(1L)).thenReturn(Optional.of(company));
        when(vendorRepo.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(vendor));
        when(billRepo.findByCompanyIdAndId(1L, 500L)).thenReturn(Optional.of(orig));
        when(billRepo.sumDebitedQuantitiesByOriginalLine(1L, 500L, null)).thenReturn(List.of());

        // 1) Unlinked line rejected
        BillRequest unlinkedReq = new BillRequest(
                BillDocType.DEBIT_NOTE, null, 20L, LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 23),
                "SAR", BigDecimal.ONE, null,
                List.of(new BillLineRequest((short) 1, null, 1L, null, "Freeform return",
                        BigDecimal.ONE, new BigDecimal("50.00"), null, null, null)),
                500L, "Defective", false);
        BusinessException unlinkedEx = assertThrows(BusinessException.class, () -> service.createBill(unlinkedReq));
        assertEquals("ORIGINAL_LINE_REQUIRED", unlinkedEx.getCode());

        // 2) Unit price > original bill unit price rejected
        BillRequest overpricedReq = new BillRequest(
                BillDocType.DEBIT_NOTE, null, 20L, LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 23),
                "SAR", BigDecimal.ONE, null,
                List.of(new BillLineRequest((short) 1, null, 1L, null, "Overpriced return",
                        BigDecimal.ONE, new BigDecimal("120.00"), null, null, 600L)),
                500L, "Defective", false);
        BusinessException priceEx = assertThrows(BusinessException.class, () -> service.createBill(overpricedReq));
        assertEquals("DEBIT_PRICE_EXCEEDS_ORIGINAL", priceEx.getCode());

        // 3) Cumulative debited total exceeding original bill total rejected on posting
        Bill dn = new Bill();
        dn.setId(700L);
        dn.setCompanyId(1L);
        dn.setDocType(BillDocType.DEBIT_NOTE);
        dn.setStatus(BillStatus.DRAFT);
        dn.setVendorId(20L);
        dn.setOriginalBillId(500L);
        dn.setTotal(new BigDecimal("100.00"));
        BillLine dnLine = new BillLine();
        dnLine.setOriginalBillLineId(600L);
        dnLine.setDescription("Return");
        dnLine.setQuantity(BigDecimal.ONE);
        dnLine.setUnitPrice(new BigDecimal("100.00"));
        dn.setLines(List.of(dnLine));

        when(billRepo.sumDebitedQuantitiesByOriginalLine(1L, 500L, 700L)).thenReturn(List.of());
        when(billRepo.sumDebitedAmountByOriginalBill(1L, 500L, 700L)).thenReturn(new BigDecimal("50.00"));
        BusinessException capEx = assertThrows(BusinessException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "validateReturnQuantitiesForPosting", 1L, dn));
        assertEquals("DEBIT_AMOUNT_EXCEEDS_ORIGINAL", capEx.getCode());
    }

    @Test
    void quotationServiceRejectsCrossTenantReferences() {
        QuotationRepository quoteRepo = mock(QuotationRepository.class);
        QuotationLineRepository quoteLineRepo = mock(QuotationLineRepository.class);
        OpportunityRepository oppRepo = mock(OpportunityRepository.class);
        CustomerRepository custRepo = mock(CustomerRepository.class);
        LeadRepository leadRepo = mock(LeadRepository.class);
        TaxRateRepository taxRepo = mock(TaxRateRepository.class);
        ItemRepository itemRepo = mock(ItemRepository.class);
        CompanyRepository companyRepo = mock(CompanyRepository.class);
        NumberSeriesService numberSeries = mock(NumberSeriesService.class);

        QuotationServiceImpl service = new QuotationServiceImpl(
                quoteRepo, quoteLineRepo, oppRepo, custRepo, leadRepo, taxRepo,
                null, itemRepo, null, null, companyRepo, numberSeries,
                new TaxCalculator(), null, null, null);

        Company company = validCompany();
        company.setId(1L);
        company.setBaseCurrency("SAR");
        when(companyRepo.findById(1L)).thenReturn(Optional.of(company));
        when(numberSeries.generateNextNumber(eq(1L), any(com.backend.finledger.common.DocType.class)))
                .thenReturn("QT-2026-0001");

        // Cross-tenant customerId
        when(custRepo.findByCompanyIdAndId(1L, 999L)).thenReturn(Optional.empty());
        QuotationRequest badCust = new QuotationRequest(
                null, 999L, null, LocalDate.of(2026, 12, 23), LocalDate.of(2027, 1, 22), "SAR",
                List.of(new QuotationLineRequest((short) 1, null, "Item", BigDecimal.ONE, new BigDecimal("100"), BigDecimal.ZERO, null)));
        assertEquals("CUSTOMER_NOT_FOUND",
                assertThrows(BusinessException.class, () -> service.createQuotation(badCust)).getCode());

        // Valid customer, cross-tenant itemId
        Customer validCust = validB2bCustomer();
        validCust.setId(10L);
        when(custRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(validCust));
        when(itemRepo.findByCompanyIdAndId(1L, 888L)).thenReturn(Optional.empty());
        QuotationRequest badItem = new QuotationRequest(
                null, 10L, null, LocalDate.of(2026, 12, 23), LocalDate.of(2027, 1, 22), "SAR",
                List.of(new QuotationLineRequest((short) 1, 888L, "Foreign item", BigDecimal.ONE, new BigDecimal("100"), BigDecimal.ZERO, null)));
        assertEquals("ITEM_NOT_FOUND",
                assertThrows(BusinessException.class, () -> service.createQuotation(badItem)).getCode());

        // Valid customer & item, cross-tenant taxRateId
        Item validItem = new Item();
        validItem.setId(5L);
        when(itemRepo.findByCompanyIdAndId(1L, 5L)).thenReturn(Optional.of(validItem));
        when(taxRepo.findByCompanyIdAndId(1L, 777L)).thenReturn(Optional.empty());
        QuotationRequest badTax = new QuotationRequest(
                null, 10L, null, LocalDate.of(2026, 12, 23), LocalDate.of(2027, 1, 22), "SAR",
                List.of(new QuotationLineRequest((short) 1, 5L, "Valid item", BigDecimal.ONE, new BigDecimal("100"), BigDecimal.ZERO, 777L)));
        assertEquals("TAX_RATE_NOT_FOUND",
                assertThrows(BusinessException.class, () -> service.createQuotation(badTax)).getCode());
    }

    @Test
    void ublXmlBuilderHandlesNonSarTaxTotalAndRejectsCreditNoteWithoutBillingRef() throws Exception {
        ZatcaUblXmlBuilder builder = new ZatcaUblXmlBuilder();
        Company company = validCompany();
        Customer buyer = validB2bCustomer();

        TaxRate zero = new TaxRate(1L, "Z0", "Zero rated", BigDecimal.ZERO, TaxType.ZERO);
        zero.setId(2L);

        // USD invoice: 100.00 subtotal, 15.00 USD tax @ 3.75 => 56.25 SAR summary TaxTotal
        Invoice usdInv = new Invoice();
        usdInv.setInvoiceNo("INV-USD-001");
        usdInv.setDocType(InvoiceDocType.INVOICE);
        usdInv.setInvoiceDate(LocalDate.of(2026, 12, 23));
        usdInv.setCurrencyCode("USD");
        usdInv.setExchangeRate(new BigDecimal("3.750000"));
        usdInv.setSubtotal(new BigDecimal("100.00"));
        usdInv.setDiscountTotal(BigDecimal.ZERO);
        usdInv.setTaxTotal(new BigDecimal("15.00"));
        usdInv.setTotal(new BigDecimal("115.00"));

        InvoiceLine line = new InvoiceLine();
        line.setLineNo((short) 1);
        line.setDescription("Export Item");
        line.setQuantity(BigDecimal.ONE);
        line.setUnitPrice(new BigDecimal("100.00"));
        line.setTaxRateId(2L);
        line.setTaxAmount(BigDecimal.ZERO);
        line.setLineTotal(new BigDecimal("100.00"));
        usdInv.setLines(List.of(line));

        String xml = builder.buildInvoiceXml(usdInv, company, buyer, Map.of(2L, zero), 1L, ZatcaConfig.INITIAL_PIH);
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        Document doc = dbf.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));

        NodeList taxTotals = doc.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CAC, "TaxTotal");
        Element summaryTax = (Element) ((Element) taxTotals.item(0))
                .getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CBC, "TaxAmount").item(0);
        assertEquals("SAR", summaryTax.getAttribute("currencyID"));
        assertEquals("56.25", summaryTax.getTextContent());

        Element detailTax = (Element) ((Element) taxTotals.item(1))
                .getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CBC, "TaxAmount").item(0);
        assertEquals("USD", detailTax.getAttribute("currencyID"));
        assertEquals("15.00", detailTax.getTextContent());

        // Line-level ClassifiedTaxCategory includes exemption reason for Z category
        Element classified = (Element) doc.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CAC, "ClassifiedTaxCategory").item(0);
        assertEquals("VATEX-SA-32",
                classified.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CBC, "TaxExemptionReasonCode").item(0).getTextContent());

        // Credit Note (381) without originalInvoiceNo must fail fast
        Invoice cnNoRef = new Invoice();
        cnNoRef.setInvoiceNo("CN-NOREF-1");
        cnNoRef.setDocType(InvoiceDocType.CREDIT_NOTE);
        cnNoRef.setInvoiceDate(LocalDate.of(2026, 12, 23));
        cnNoRef.setCurrencyCode("SAR");
        cnNoRef.setLines(List.of(line));

        BusinessException refEx = assertThrows(BusinessException.class,
                () -> builder.buildInvoiceXml(cnNoRef, company, buyer, Map.of(2L, zero), 2L, ZatcaConfig.INITIAL_PIH));
        assertEquals("ZATCA_BILLING_REF_REQUIRED", refEx.getCode());
    }

    @Test
    void zatcaSubmissionPersistsPendingReconciliationAndIcvOnReadTimeout() throws Exception {
        InvoiceRepository invoiceRepo = mock(InvoiceRepository.class);
        CustomerRepository customerRepo = mock(CustomerRepository.class);
        CompanyRepository companyRepo = mock(CompanyRepository.class);
        TaxRateRepository taxRateRepo = mock(TaxRateRepository.class);
        ZatcaConfigRepository configRepo = mock(ZatcaConfigRepository.class);
        ZatcaCryptoUtil cryptoUtil = mock(ZatcaCryptoUtil.class);
        ZatcaCsrService csrService = new ZatcaCsrService();
        ZatcaUblXmlBuilder xmlBuilder = new ZatcaUblXmlBuilder();
        ZatcaXmlSigner xmlSigner = new ZatcaXmlSigner();
        ZatcaTlvQrGenerator qrGen = new ZatcaTlvQrGenerator();
        ZatcaApiClient apiClient = mock(ZatcaApiClient.class);

        KeyPair kp = csrService.generateSecp256k1KeyPair();
        X509Certificate cert = selfSignedCert(kp);
        // ZATCA binarySecurityToken is Base64 of the Base64-encoded DER certificate string
        String certInnerB64 = Base64.getEncoder().encodeToString(cert.getEncoded());
        String certB64 = Base64.getEncoder().encodeToString(certInnerB64.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String privKeyB64 = Base64.getEncoder().encodeToString(kp.getPrivate().getEncoded());

        ZatcaConfig config = new ZatcaConfig();
        config.setCompanyId(1L);
        config.setEnvironment(ZatcaEnvironment.SANDBOX);
        config.setProductionCsid(certB64);
        config.setProductionSecret("secret");
        config.setPrivateKeyEncrypted("enc-key");
        config.setIcvCounter(4L);
        config.setLastInvoiceHash(ZatcaConfig.INITIAL_PIH);

        Company company = validCompany();
        company.setId(1L);
        Customer buyer = validB2bCustomer();
        buyer.setId(10L);

        TaxRate vat15 = new TaxRate(1L, "VAT15", "Standard 15%", new BigDecimal("15.00"), TaxType.STANDARD);
        vat15.setId(1L);

        Invoice inv = new Invoice();
        inv.setId(99L);
        inv.setCompanyId(1L);
        inv.setInvoiceNo("INV-TIMEOUT-1");
        inv.setDocType(InvoiceDocType.INVOICE);
        inv.setStatus(InvoiceStatus.SENT);
        inv.setZatcaStatus(ZatcaStatus.NOT_SUBMITTED);
        inv.setCustomerId(10L);
        inv.setInvoiceDate(LocalDate.of(2026, 12, 23));
        inv.setCurrencyCode("SAR");
        inv.setSubtotal(new BigDecimal("100.00"));
        inv.setDiscountTotal(BigDecimal.ZERO);
        inv.setTaxTotal(new BigDecimal("15.00"));
        inv.setTotal(new BigDecimal("115.00"));
        InvoiceLine line = new InvoiceLine();
        line.setLineNo((short) 1);
        line.setDescription("Timeout Test Item");
        line.setQuantity(BigDecimal.ONE);
        line.setUnitPrice(new BigDecimal("100.00"));
        line.setTaxRateId(1L);
        line.setTaxAmount(new BigDecimal("15.00"));
        line.setLineTotal(new BigDecimal("115.00"));
        inv.setLines(List.of(line));

        when(configRepo.findByCompanyIdForUpdate(1L)).thenReturn(Optional.of(config));
        when(invoiceRepo.findByCompanyIdAndIdForUpdate(1L, 99L)).thenReturn(Optional.of(inv));
        when(companyRepo.findById(1L)).thenReturn(Optional.of(company));
        when(customerRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(buyer));
        when(taxRateRepo.findByCompanyId(1L)).thenReturn(List.of(vat15));
        when(cryptoUtil.decrypt("enc-key")).thenReturn(privKeyB64);
        when(apiClient.clearStandardInvoice(any(), any(), any(), any(), any(), any()))
                .thenThrow(new ResourceAccessException("Read timed out"));

        ZatcaInvoiceSubmissionService service = new ZatcaInvoiceSubmissionService(
                invoiceRepo, customerRepo, companyRepo, taxRateRepo, configRepo,
                cryptoUtil, csrService, xmlBuilder, xmlSigner, qrGen, apiClient);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.submitInvoice(1L, 99L));
        assertEquals("ZATCA_SUBMISSION_TIMEOUT", ex.getCode());
        assertEquals(5L, config.getIcvCounter());
        assertEquals(ZatcaStatus.PENDING_RECONCILIATION, inv.getZatcaStatus());
        assertEquals(5L, inv.getZatcaIcv());
        assertNotNull(inv.getZatcaUuid());
        verify(configRepo).save(config);
        verify(invoiceRepo).save(inv);

        // Subsequent resubmission attempt must be blocked while PENDING_RECONCILIATION
        BusinessException blocked = assertThrows(BusinessException.class, () -> service.submitInvoice(1L, 99L));
        assertEquals("ZATCA_PENDING_RECONCILIATION", blocked.getCode());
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

    private static X509Certificate selfSignedCert(KeyPair kp) throws Exception {
        X500Name name = new X500Name("CN=RYD01-300000000000003, O=FinLedger, C=SA");
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withECDSA")
                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                .build(kp.getPrivate());
        JcaX509v3CertificateBuilder cb = new JcaX509v3CertificateBuilder(
                name, BigInteger.ONE,
                Date.from(Instant.now().minusSeconds(60)),
                Date.from(Instant.now().plusSeconds(86400)),
                name, kp.getPublic());
        return new JcaX509CertificateConverter()
                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                .getCertificate(cb.build(signer));
    }
}
