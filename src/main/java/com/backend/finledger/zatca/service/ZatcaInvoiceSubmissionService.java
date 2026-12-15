package com.backend.finledger.zatca.service;

import com.backend.finledger.common.BusinessException;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.sales.entity.Customer;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceStatus;
import com.backend.finledger.sales.repository.CustomerRepository;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.tax.entity.TaxRate;
import com.backend.finledger.tax.repository.TaxRateRepository;
import com.backend.finledger.zatca.client.ZatcaApiClient;
import com.backend.finledger.zatca.client.ZatcaSubmissionResult;
import com.backend.finledger.zatca.crypto.ZatcaCryptoUtil;
import com.backend.finledger.zatca.csr.ZatcaCsrService;
import com.backend.finledger.zatca.entity.ZatcaConfig;
import com.backend.finledger.zatca.entity.ZatcaEnvironment;
import com.backend.finledger.zatca.entity.ZatcaStatus;
import com.backend.finledger.zatca.qr.ZatcaTlvQrGenerator;
import com.backend.finledger.zatca.repository.ZatcaConfigRepository;
import com.backend.finledger.zatca.signing.ZatcaXmlSigner;
import com.backend.finledger.zatca.xml.ZatcaUblXmlBuilder;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Handles transactional ZATCA Phase 2 invoice submission (clearance for B2B Standard,
 * reporting for B2C Simplified) with pessimistic locking on ZatcaConfig to protect ICV/PIH chain.
 */
@Service
public class ZatcaInvoiceSubmissionService {

    private final InvoiceRepository invoiceRepository;
    private final CustomerRepository customerRepository;
    private final CompanyRepository companyRepository;
    private final TaxRateRepository taxRateRepository;
    private final ZatcaConfigRepository configRepository;
    private final ZatcaCryptoUtil cryptoUtil;
    private final ZatcaCsrService csrService;
    private final ZatcaUblXmlBuilder xmlBuilder;
    private final ZatcaXmlSigner xmlSigner;
    private final ZatcaTlvQrGenerator qrGenerator;
    private final ZatcaApiClient apiClient;

    public ZatcaInvoiceSubmissionService(
            InvoiceRepository invoiceRepository,
            CustomerRepository customerRepository,
            CompanyRepository companyRepository,
            TaxRateRepository taxRateRepository,
            ZatcaConfigRepository configRepository,
            ZatcaCryptoUtil cryptoUtil,
            ZatcaCsrService csrService,
            ZatcaUblXmlBuilder xmlBuilder,
            ZatcaXmlSigner xmlSigner,
            ZatcaTlvQrGenerator qrGenerator,
            ZatcaApiClient apiClient
    ) {
        this.invoiceRepository = invoiceRepository;
        this.customerRepository = customerRepository;
        this.companyRepository = companyRepository;
        this.taxRateRepository = taxRateRepository;
        this.configRepository = configRepository;
        this.cryptoUtil = cryptoUtil;
        this.csrService = csrService;
        this.xmlBuilder = xmlBuilder;
        this.xmlSigner = xmlSigner;
        this.qrGenerator = qrGenerator;
        this.apiClient = apiClient;
    }

    @Transactional
    public Invoice submitInvoice(Long companyId, Long invoiceId) {
        Invoice invoice = invoiceRepository.findByCompanyIdAndId(companyId, invoiceId)
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Invoice not found: " + invoiceId));

        if (invoice.getStatus() == InvoiceStatus.DRAFT || invoice.getStatus() == InvoiceStatus.VOID) {
            throw new BusinessException("ZATCA_INVALID_INVOICE_STATUS",
                    "Only posted (non-draft, non-void) invoices can be submitted to ZATCA");
        }
        if (invoice.getZatcaStatus() == ZatcaStatus.CLEARED
                || invoice.getZatcaStatus() == ZatcaStatus.REPORTED
                || invoice.getZatcaStatus() == ZatcaStatus.WARNING) {
            return invoice;
        }

        validateLineDescriptions(invoice);

        if (invoice.getDocType() == com.backend.finledger.sales.entity.InvoiceDocType.CREDIT_NOTE
                && (invoice.getOriginalInvoiceNo() == null || invoice.getOriginalInvoiceNo().isBlank())) {
            throw new BusinessException("ZATCA_BILLING_REF_REQUIRED",
                    "Credit Note must reference an original invoice number before submitting to ZATCA.");
        }

        ZatcaConfig config = configRepository.findByCompanyIdForUpdate(companyId)
                .orElseThrow(() -> new BusinessException("ZATCA_NOT_ONBOARDED",
                        "Company is not onboarded with ZATCA"));

        if (config.getProductionCsid() == null || config.getProductionCsid().isBlank()
                || config.getPrivateKeyEncrypted() == null || config.getPrivateKeyEncrypted().isBlank()) {
            throw new BusinessException("ZATCA_NOT_ONBOARDED",
                    "Production CSID is missing; complete ZATCA onboarding first");
        }

        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new BusinessException("COMPANY_NOT_FOUND", "Company not found: " + companyId));
        Customer customer = customerRepository.findByCompanyIdAndId(companyId, invoice.getCustomerId())
                .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND", "Customer not found"));

        boolean isStandardB2B = ZatcaUblXmlBuilder.resolveIsStandardB2B(invoice, customer);
        if (isStandardB2B && (customer.getTrn() == null || customer.getTrn().isBlank())) {
            throw new BusinessException("ZATCA_TRN_REQUIRED",
                    "Standard (B2B) tax invoice requires the customer to have a TRN / Tax ID.");
        }

        if (invoice.getZatcaUuid() == null || invoice.getZatcaUuid().isBlank()) {
            invoice.setZatcaUuid(UUID.randomUUID().toString());
        }

        long nextIcv = (config.getIcvCounter() != null ? config.getIcvCounter() : 0L) + 1L;
        String prevHash = (config.getLastInvoiceHash() != null && !config.getLastInvoiceHash().isBlank())
                ? config.getLastInvoiceHash()
                : ZatcaConfig.INITIAL_PIH;

        invoice.setZatcaIcv(nextIcv);
        invoice.setZatcaPrevHash(prevHash);

        Map<Long, TaxRate> taxRatesById = taxRateRepository.findByCompanyId(companyId).stream()
                .collect(Collectors.toMap(TaxRate::getId, Function.identity(), (a, b) -> a));

        String rawXml = xmlBuilder.buildInvoiceXml(invoice, company, customer, taxRatesById, nextIcv, prevHash);

        String privateKeyBase64 = cryptoUtil.decrypt(config.getPrivateKeyEncrypted());
        PrivateKey privateKey = csrService.decodePrivateKey(privateKeyBase64);
        X509Certificate prodCert = decodeCertificate(config.getProductionCsid());
        if (prodCert == null) {
            throw new BusinessException("ZATCA_INVALID_CSID",
                    "Production CSID certificate could not be decoded; re-onboard or renew CSID");
        }

        ZatcaXmlSigner.SignedXmlResult signed = xmlSigner.signXml(rawXml, privateKey, prodCert);
        invoice.setZatcaHash(signed.invoiceHashBase64());

        String timestampIso = ZatcaUblXmlBuilder.extractIssueTimestamp(rawXml);
        byte[] pubKeyBytes = prodCert.getPublicKey().getEncoded();
        byte[] caSigBytes = prodCert.getSignature();
        String sellerVat = (company.getTrn() != null && !company.getTrn().isBlank())
                ? company.getTrn().trim()
                : ZatcaUblXmlBuilder.DEFAULT_SANDBOX_TRN;

        String localQr = qrGenerator.generateQrBase64(new ZatcaTlvQrGenerator.TlvQrInput(
                company.getLegalName(),
                sellerVat,
                timestampIso,
                scale2(invoice.getTotal()),
                scale2(invoice.getTaxTotal()),
                signed.invoiceHashBase64(),
                signed.signatureBase64(),
                pubKeyBytes,
                caSigBytes,
                !isStandardB2B
        ));

        String signedXmlWithQr = xmlSigner.embedQrCode(signed.signedXml(), localQr);
        if (signedXmlWithQr.contains("QR_PLACEHOLDER")) {
            throw new IllegalStateException("ZATCA XML still contains QR_PLACEHOLDER before submission");
        }
        String xmlBase64 = Base64.getEncoder().encodeToString(signedXmlWithQr.getBytes(StandardCharsets.UTF_8));

        ZatcaEnvironment env = config.getEnvironment() != null ? config.getEnvironment() : ZatcaEnvironment.SANDBOX;
        ZatcaSubmissionResult result = isStandardB2B
                ? apiClient.clearStandardInvoice(env, config.getProductionCsid(), config.getProductionSecret(),
                        signed.invoiceHashBase64(), invoice.getZatcaUuid(), xmlBase64)
                : apiClient.reportSimplifiedInvoice(env, config.getProductionCsid(), config.getProductionSecret(),
                        signed.invoiceHashBase64(), invoice.getZatcaUuid(), xmlBase64);

        invoice.setZatcaSubmittedAt(Instant.now());

        if (result.isSuccess()) {
            boolean hasWarnings = "WARNING".equalsIgnoreCase(result.validationStatus())
                    || (result.warningMessages() != null && !result.warningMessages().isEmpty());

            if (isStandardB2B) {
                String clearedXml = decodeClearedXml(result.clearedInvoiceBase64(), signedXmlWithQr);
                String clearedQr = extractQrFromXml(clearedXml);
                invoice.setZatcaSignedXml(clearedXml);
                invoice.setZatcaQrCode(clearedQr != null && !clearedQr.isBlank() ? clearedQr : localQr);
                invoice.setZatcaStatus(hasWarnings ? ZatcaStatus.WARNING : ZatcaStatus.CLEARED);
            } else {
                invoice.setZatcaSignedXml(signedXmlWithQr);
                invoice.setZatcaQrCode(localQr);
                invoice.setZatcaStatus(hasWarnings ? ZatcaStatus.WARNING : ZatcaStatus.REPORTED);
            }
            invoice.setZatcaError(hasWarnings ? String.join("; ", result.warningMessages()) : null);

            config.setIcvCounter(nextIcv);
            config.setLastInvoiceHash(signed.invoiceHashBase64());
            configRepository.save(config);
        } else {
            invoice.setZatcaSignedXml(signedXmlWithQr);
            invoice.setZatcaStatus(ZatcaStatus.REJECTED);
            List<String> errors = result.errorMessages();
            invoice.setZatcaError((errors != null && !errors.isEmpty())
                    ? String.join("; ", errors)
                    : "ZATCA rejected invoice (status: " + result.validationStatus() + ")");
        }

        return invoiceRepository.save(invoice);
    }

    @Transactional(readOnly = true)
    public String getInvoiceXml(Long companyId, Long invoiceId) {
        Invoice invoice = invoiceRepository.findByCompanyIdAndId(companyId, invoiceId)
                .orElseThrow(() -> new BusinessException("INVOICE_NOT_FOUND", "Invoice not found: " + invoiceId));
        if (invoice.getZatcaSignedXml() == null || invoice.getZatcaSignedXml().isBlank()) {
            throw new BusinessException("ZATCA_XML_NOT_FOUND",
                    "No ZATCA signed XML is available for invoice " + invoice.getInvoiceNo());
        }
        return invoice.getZatcaSignedXml();
    }

    private static String decodeClearedXml(String clearedInvoiceBase64, String fallbackXml) {
        if (clearedInvoiceBase64 == null || clearedInvoiceBase64.isBlank()) {
            return fallbackXml;
        }
        try {
            return new String(Base64.getDecoder().decode(clearedInvoiceBase64), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            return fallbackXml;
        }
    }

    private static String extractQrFromXml(String xml) {
        if (xml == null || xml.isBlank()) {
            return null;
        }
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            Document doc = dbf.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
            NodeList refs = doc.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CAC, "AdditionalDocumentReference");
            for (int i = 0; i < refs.getLength(); i++) {
                Element ref = (Element) refs.item(i);
                NodeList ids = ref.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CBC, "ID");
                if (ids.getLength() > 0 && "QR".equals(ids.item(0).getTextContent())) {
                    NodeList bins = ref.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CBC, "EmbeddedDocumentBinaryObject");
                    if (bins.getLength() > 0) {
                        return bins.item(0).getTextContent();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static X509Certificate decodeCertificate(String binarySecurityToken) {
        if (binarySecurityToken == null || binarySecurityToken.isBlank()) {
            return null;
        }
        try {
            byte[] der = Base64.getDecoder().decode(binarySecurityToken);
            String maybePem = new String(der, StandardCharsets.UTF_8);
            byte[] certBytes = maybePem.contains("BEGIN CERTIFICATE")
                    ? der
                    : Base64.getDecoder().decode(maybePem.trim());
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            return (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(certBytes));
        } catch (Exception ex) {
            return null;
        }
    }

    private static String scale2(BigDecimal val) {
        return (val != null ? val : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static void validateLineDescriptions(Invoice invoice) {
        if (invoice.getLines() == null || invoice.getLines().isEmpty()) {
            return;
        }
        int idx = 1;
        for (var line : invoice.getLines()) {
            String desc = line.getDescription() != null ? line.getDescription().trim() : "";
            if (desc.length() < 3 || desc.length() > 1000) {
                int lineNo = line.getLineNo() != null ? line.getLineNo() : idx;
                throw new BusinessException("ZATCA_INVALID_LINE_DESCRIPTION",
                        "ZATCA BR-KSA-F-06-C19: Line #" + lineNo
                                + " item description/name must be between 3 and 1000 characters (got "
                                + desc.length() + ").");
            }
            idx++;
        }
    }
}
