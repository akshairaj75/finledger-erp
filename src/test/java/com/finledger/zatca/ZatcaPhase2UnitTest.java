package com.finledger.zatca;

import com.backend.finledger.company.entity.Company;
import com.backend.finledger.sales.entity.Customer;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceDocType;
import com.backend.finledger.sales.entity.InvoiceLine;
import com.backend.finledger.tax.entity.TaxRate;
import com.backend.finledger.tax.entity.TaxType;
import com.backend.finledger.zatca.config.ZatcaProperties;
import com.backend.finledger.zatca.crypto.ZatcaCryptoUtil;
import com.backend.finledger.zatca.csr.ZatcaCsrService;
import com.backend.finledger.zatca.entity.ZatcaConfig;
import com.backend.finledger.zatca.entity.ZatcaEnvironment;
import com.backend.finledger.zatca.qr.ZatcaTlvQrGenerator;
import com.backend.finledger.zatca.signing.ZatcaXmlSigner;
import com.backend.finledger.zatca.xml.ZatcaUblXmlBuilder;
import com.backend.finledger.zatca.xml.ZatcaUblXmlBuilder.ZatcaInvoiceTypeCode;

import org.bouncycastle.asn1.ASN1OctetString;
import org.bouncycastle.asn1.ASN1Primitive;
import org.bouncycastle.asn1.DERPrintableString;
import org.bouncycastle.asn1.pkcs.Attribute;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.Extensions;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ZatcaPhase2UnitTest {

    @Test
    void cryptoUtilEncryptsAndDecryptsWithRandomIv() {
        ZatcaProperties props = new ZatcaProperties();
        props.setEncryptionKey("dev-32-byte-placeholder-key-1234");
        ZatcaCryptoUtil util = new ZatcaCryptoUtil(props);

        String secret = "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgSamplePrivateKey";
        String enc1 = util.encrypt(secret);
        String enc2 = util.encrypt(secret);

        assertNotNull(enc1);
        assertNotEquals(secret, enc1);
        assertNotEquals(enc1, enc2, "Each AES-GCM encryption should use a fresh random IV");
        assertEquals(secret, util.decrypt(enc1));
        assertEquals(secret, util.decrypt(enc2));
    }

    @Test
    void csrServiceGeneratesSecp256k1CsrWithTemplateAndSanExtensions() throws Exception {
        ZatcaCsrService service = new ZatcaCsrService();
        Company company = new Company();
        company.setCode("RYD01");
        company.setLegalName("FinLedger Trading LLC");
        company.setTrn("300000000000003");
        company.setStreetName("King Fahd Rd");
        company.setDistrict("Olaya");
        company.setCity("Riyadh");

        ZatcaCsrService.CsrGenerationResult sandboxCsr = service.generateCsr(company, ZatcaEnvironment.SANDBOX);
        assertTrue(sandboxCsr.csrPem().contains("BEGIN CERTIFICATE REQUEST"));
        assertTrue(sandboxCsr.egsSerialNumber().startsWith("1-FinLedger|2-ERP|3-"));

        byte[] pemBytes = Base64.getDecoder().decode(sandboxCsr.csrBase64());
        String decodedPem = new String(pemBytes, StandardCharsets.UTF_8);
        assertEquals(sandboxCsr.csrPem(), decodedPem);

        // Extract DER from PEM
        String base64Body = decodedPem
                .replace("-----BEGIN CERTIFICATE REQUEST-----", "")
                .replace("-----END CERTIFICATE REQUEST-----", "")
                .replaceAll("\\s+", "");
        PKCS10CertificationRequest pkcs10 = new PKCS10CertificationRequest(Base64.getDecoder().decode(base64Body));
        assertTrue(pkcs10.getSubject().toString().contains("C=SA"));
        assertTrue(pkcs10.getSubject().toString().contains("O=FinLedger Trading LLC"));

        Attribute[] attrs = pkcs10.getAttributes(PKCSObjectIdentifiers.pkcs_9_at_extensionRequest);
        assertEquals(1, attrs.length);
        Extensions exts = Extensions.getInstance(attrs[0].getAttrValues().getObjectAt(0));

        Extension templateExt = exts.getExtension(ZatcaCsrService.CERT_TEMPLATE_OID);
        assertNotNull(templateExt);
        ASN1Primitive templateAsn1 = ASN1Primitive.fromByteArray(
                ASN1OctetString.getInstance(templateExt.getExtnValue()).getOctets());
        assertInstanceOf(DERPrintableString.class, templateAsn1);
        assertEquals("TSTZATCA-Code-Signing", ((DERPrintableString) templateAsn1).getString());

        Extension sanExt = exts.getExtension(Extension.subjectAlternativeName);
        assertNotNull(sanExt);
        GeneralNames sanNames = GeneralNames.getInstance(sanExt.getParsedValue());
        X500Name sanDirName = X500Name.getInstance(sanNames.getNames()[0].getName());
        assertTrue(sanDirName.getRDNs(new org.bouncycastle.asn1.ASN1ObjectIdentifier("2.5.4.4")).length > 0,
                "SAN must contain SN under OID 2.5.4.4 (surname)");

        assertEquals("PREZATCA-Code-Signing", ZatcaCsrService.resolveTemplateName(ZatcaEnvironment.SIMULATION));
        assertEquals("ZATCA-Code-Signing", ZatcaCsrService.resolveTemplateName(ZatcaEnvironment.PRODUCTION));
    }

    @Test
    void tlvQrGeneratorHandlesArabicUtf8AndTags1To9() {
        ZatcaTlvQrGenerator generator = new ZatcaTlvQrGenerator();
        String arabicSeller = "شركة فينليدجر للتجارة";
        String dummySigB64 = "MEQCIA==";
        byte[] dummyPub = new byte[]{0x04, 0x11, 0x22, 0x33};
        byte[] dummyCaSig = new byte[]{0x30, 0x45, 0x02, 0x21, 0x09, 0x08};

        ZatcaTlvQrGenerator.TlvQrInput simplifiedInput = new ZatcaTlvQrGenerator.TlvQrInput(
                arabicSeller,
                "300000000000003",
                "2026-12-10T10:30:00Z",
                "115.00",
                "15.00",
                "NWZlY2ViNjZmZmM4NmYzOGQ5NTI3ODZjNmQ2OTZjNzljMmRiYzIzOWRkNGU5MWI0NjcyOWQ3M2EyN2ZiNTdlOQ==",
                dummySigB64,
                dummyPub,
                dummyCaSig,
                true
        );

        String qrBase64 = generator.generateQrBase64(simplifiedInput);
        Map<Integer, byte[]> decoded = generator.decodeTlv(qrBase64);

        assertEquals(9, decoded.size());
        assertEquals(arabicSeller, new String(decoded.get(1), StandardCharsets.UTF_8));
        assertEquals(arabicSeller.getBytes(StandardCharsets.UTF_8).length, decoded.get(1).length);
        assertNotEquals(arabicSeller.length(), decoded.get(1).length, "Arabic UTF-8 byte length differs from char count");
        assertEquals("300000000000003", new String(decoded.get(2), StandardCharsets.UTF_8));
        assertEquals("115.00", new String(decoded.get(4), StandardCharsets.UTF_8));
        assertEquals("15.00", new String(decoded.get(5), StandardCharsets.UTF_8));
        assertEquals(dummySigB64, new String(decoded.get(7), StandardCharsets.UTF_8));
        assertArrayEquals(dummyPub, decoded.get(8));
        assertArrayEquals(dummyCaSig, decoded.get(9));

        // Standard B2B omits Tag 9
        ZatcaTlvQrGenerator.TlvQrInput standardInput = new ZatcaTlvQrGenerator.TlvQrInput(
                arabicSeller, "300000000000003", "2026-12-10T10:30:00Z",
                "115.00", "15.00", "abc=", dummySigB64, dummyPub, dummyCaSig, false
        );
        Map<Integer, byte[]> decodedStd = generator.decodeTlv(generator.generateQrBase64(standardInput));
        assertEquals(8, decodedStd.size());
        assertNull(decodedStd.get(9));
    }

    @Test
    void ublXmlBuilderMapsTaxCategoriesAndDocTypesAndSignsCleanly() {
        ZatcaUblXmlBuilder builder = new ZatcaUblXmlBuilder();
        Company company = new Company();
        company.setLegalName("FinLedger Co");
        company.setTrn("300000000000003");
        company.setCrNumber("1010010000");
        company.setCountryCode("SA");

        Customer b2bCustomer = new Customer();
        b2bCustomer.setName("Buyer LLC");
        b2bCustomer.setTrn("311111111111113");
        b2bCustomer.setCountryCode("SA");

        TaxRate std = new TaxRate(1L, "S15", "Standard 15%", new BigDecimal("15.00"), TaxType.STANDARD);
        std.setId(1L);
        TaxRate zero = new TaxRate(1L, "Z0", "Zero", BigDecimal.ZERO, TaxType.ZERO);
        zero.setId(2L);
        TaxRate exempt = new TaxRate(1L, "E0", "Exempt", BigDecimal.ZERO, TaxType.EXEMPT);
        exempt.setId(3L);
        TaxRate oos = new TaxRate(1L, "O0", "Out of Scope", BigDecimal.ZERO, TaxType.OUT_OF_SCOPE);
        oos.setId(4L);

        Map<Long, TaxRate> rates = Map.of(1L, std, 2L, zero, 3L, exempt, 4L, oos);

        Invoice inv = new Invoice();
        inv.setInvoiceNo("INV-2026-001");
        inv.setDocType(InvoiceDocType.INVOICE);
        inv.setInvoiceDate(LocalDate.of(2026, 12, 10));
        inv.setCurrencyCode("SAR");
        inv.setSubtotal(new BigDecimal("400.00"));
        inv.setDiscountTotal(BigDecimal.ZERO);
        inv.setTaxTotal(new BigDecimal("15.00"));
        inv.setTotal(new BigDecimal("415.00"));

        InvoiceLine l1 = new InvoiceLine();
        l1.setLineNo((short) 1);
        l1.setDescription("Standard Item");
        l1.setQuantity(BigDecimal.ONE);
        l1.setUnitPrice(new BigDecimal("100.00"));
        l1.setTaxRateId(1L);
        l1.setTaxAmount(new BigDecimal("15.00"));
        l1.setLineTotal(new BigDecimal("115.00"));

        InvoiceLine l2 = new InvoiceLine();
        l2.setLineNo((short) 2);
        l2.setDescription("Zero Item");
        l2.setQuantity(BigDecimal.ONE);
        l2.setUnitPrice(new BigDecimal("100.00"));
        l2.setTaxRateId(2L);
        l2.setTaxAmount(BigDecimal.ZERO);
        l2.setLineTotal(new BigDecimal("100.00"));

        InvoiceLine l3 = new InvoiceLine();
        l3.setLineNo((short) 3);
        l3.setDescription("Exempt Item");
        l3.setQuantity(BigDecimal.ONE);
        l3.setUnitPrice(new BigDecimal("100.00"));
        l3.setTaxRateId(3L);
        l3.setTaxAmount(BigDecimal.ZERO);
        l3.setLineTotal(new BigDecimal("100.00"));

        InvoiceLine l4 = new InvoiceLine();
        l4.setLineNo((short) 4);
        l4.setDescription("OOS Item");
        l4.setQuantity(BigDecimal.ONE);
        l4.setUnitPrice(new BigDecimal("100.00"));
        l4.setTaxRateId(4L);
        l4.setTaxAmount(BigDecimal.ZERO);
        l4.setLineTotal(new BigDecimal("100.00"));

        inv.setLines(List.of(l1, l2, l3, l4));

        String xml388 = builder.buildInvoiceXml(inv, company, b2bCustomer, rates, 1L, ZatcaConfig.INITIAL_PIH);
        assertTrue(xml388.contains("<cbc:InvoiceTypeCode name=\"0100000\">388</cbc:InvoiceTypeCode>"));
        assertTrue(xml388.contains("<cbc:ID>S</cbc:ID>"));
        assertTrue(xml388.contains("<cbc:ID>Z</cbc:ID>"));
        assertTrue(xml388.contains("<cbc:ID>E</cbc:ID>"));
        assertTrue(xml388.contains("<cbc:ID>O</cbc:ID>"));
        assertTrue(xml388.contains("VATEX-SA-32"));
        assertTrue(xml388.contains("VATEX-SA-29"));
        assertTrue(xml388.contains("VATEX-SA-OOS"));
        assertTrue(xml388.contains("<cbc:ID>ICV</cbc:ID>"));
        assertTrue(xml388.contains("<cbc:ID>PIH</cbc:ID>"));

        // Credit Note (381) & Debit Note (383) with Simplified B2C (0200000)
        Customer b2c = new Customer();
        b2c.setName("Walk-in");
        String xml381 = builder.buildInvoiceXml(inv, ZatcaInvoiceTypeCode.CREDIT_NOTE, company, b2c, rates, 2L, ZatcaConfig.INITIAL_PIH);
        assertTrue(xml381.contains("<cbc:InvoiceTypeCode name=\"0200000\">381</cbc:InvoiceTypeCode>"));
        assertTrue(xml381.contains("cac:BillingReference"));

        String xml383 = builder.buildInvoiceXml(inv, ZatcaInvoiceTypeCode.DEBIT_NOTE, company, b2bCustomer, rates, 3L, ZatcaConfig.INITIAL_PIH);
        assertTrue(xml383.contains("<cbc:InvoiceTypeCode name=\"0100000\">383</cbc:InvoiceTypeCode>"));

        // Verify C14N 1.1 hash & secp256k1 XML signing + QR embedding (Standard & Simplified)
        ZatcaCsrService csrService = new ZatcaCsrService();
        KeyPair kp = csrService.generateSecp256k1KeyPair();
        ZatcaXmlSigner signer = new ZatcaXmlSigner();
        ZatcaTlvQrGenerator qrGen = new ZatcaTlvQrGenerator();

        ZatcaXmlSigner.SignedXmlResult signed = signer.signXml(xml388, kp.getPrivate(), null);
        assertNotNull(signed.invoiceHashBase64());
        assertFalse(signed.invoiceHashBase64().isBlank());
        assertTrue(signed.signedXml().contains("ds:SignatureValue"));
        assertTrue(signed.signedXml().contains("xades:SignedProperties"));

        String stdQr = qrGen.generateQrBase64(new ZatcaTlvQrGenerator.TlvQrInput(
                "FinLedger Co", "300000000000003", "2026-12-11T10:00:00Z",
                "415.00", "15.00", signed.invoiceHashBase64(),
                signed.signatureBase64(), kp.getPublic().getEncoded(), new byte[0], false));
        String stdXmlWithQr = signer.embedQrCode(signed.signedXml(), stdQr);
        assertFalse(stdXmlWithQr.contains("QR_PLACEHOLDER"));
        assertTrue(stdXmlWithQr.contains(stdQr));
        String tag7Utf8 = new String(qrGen.decodeTlv(stdQr).get(7), StandardCharsets.UTF_8);
        assertEquals(signed.signatureBase64(), tag7Utf8);
        assertTrue(stdXmlWithQr.contains("<ds:SignatureValue>" + tag7Utf8 + "</ds:SignatureValue>"));

        ZatcaXmlSigner.SignedXmlResult signedSimp = signer.signXml(xml381, kp.getPrivate(), null);
        String simpQr = qrGen.generateQrBase64(new ZatcaTlvQrGenerator.TlvQrInput(
                "FinLedger Co", "300000000000003", "2026-12-11T10:00:00Z",
                "415.00", "15.00", signedSimp.invoiceHashBase64(),
                signedSimp.signatureBase64(), kp.getPublic().getEncoded(), new byte[]{0x01, 0x02}, true));
        String simpXmlWithQr = signer.embedQrCode(signedSimp.signedXml(), simpQr);
        assertFalse(simpXmlWithQr.contains("QR_PLACEHOLDER"));
        assertTrue(simpXmlWithQr.contains(simpQr));
    }
}
