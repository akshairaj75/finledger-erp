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
import com.backend.finledger.zatca.validation.ZatcaValidator;
import com.backend.finledger.zatca.xml.ZatcaUblXmlBuilder;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.ResourceAccessException;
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

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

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
        // Acquire locks in strict, consistent order: ZatcaConfig FOR UPDATE -> Invoice FOR UPDATE.
        ZatcaConfig config = configRepository.findByCompanyIdForUpdate(companyId)
                .orElseThrow(() -> new BusinessException("ZATCA_NOT_ONBOARDED",
                        "Company is not onboarded with ZATCA"));

        Invoice invoice = invoiceRepository.findByCompanyIdAndIdForUpdate(companyId, invoiceId)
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
        if (invoice.getZatcaStatus() == ZatcaStatus.PENDING_RECONCILIATION) {
            throw new BusinessException("ZATCA_PENDING_RECONCILIATION",
                    "Invoice " + invoice.getInvoiceNo()
                            + " timed out during a previous ZATCA submission and is pending reconciliation. "
                            + "Do not resubmit until reconciled with ZATCA.");
        }

        if (invoice.getDocType() == com.backend.finledger.sales.entity.InvoiceDocType.CREDIT_NOTE
                && (invoice.getOriginalInvoiceNo() == null || invoice.getOriginalInvoiceNo().isBlank())) {
            throw new BusinessException("ZATCA_BILLING_REF_REQUIRED",
                    "Credit Note must reference an original invoice number before submitting to ZATCA.");
        }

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
        ZatcaValidator.validateInvoiceForZatca(invoice, company, customer);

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
        String sellerVat = company.getTrn().trim();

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
        final String assignedUuid = invoice.getZatcaUuid();
        final String assignedHash = signed.invoiceHashBase64();
        final String assignedPrevHash = prevHash;
        final String timeoutXml = signedXmlWithQr;
        final Instant submittedAt = Instant.now();

        ZatcaSubmissionResult result;
        try {
            result = isStandardB2B
                    ? apiClient.clearStandardInvoice(env, config.getProductionCsid(), config.getProductionSecret(),
                            assignedHash, assignedUuid, xmlBase64)
                    : apiClient.reportSimplifiedInvoice(env, config.getProductionCsid(), config.getProductionSecret(),
                            assignedHash, assignedUuid, xmlBase64);
        } catch (ResourceAccessException ex) {
            String errMsg = "Network/read timeout calling ZATCA (status indeterminate; reconcile before retry): "
                    + ex.getMessage();
            persistPendingReconciliation(
                    companyId, invoiceId, assignedUuid, nextIcv, assignedPrevHash,
                    assignedHash, timeoutXml, errMsg, submittedAt, invoice, config);
            throw new BusinessException("ZATCA_SUBMISSION_TIMEOUT", errMsg, ex);
        }

        invoice.setZatcaSubmittedAt(submittedAt);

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
            // Do not retain the unincremented candidate ICV on REJECTED invoices so
            // uk_invoices_company_zatca_icv allows the next invoice to reuse it cleanly.
            invoice.setZatcaIcv(null);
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
            dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
            dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            dbf.setXIncludeAware(false);
            dbf.setExpandEntityReferences(false);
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

    private void persistPendingReconciliation(
            Long companyId,
            Long invoiceId,
            String uuid,
            long icv,
            String prevHash,
            String hash,
            String signedXml,
            String errorMsg,
            Instant submittedAt,
            Invoice currentInvoice,
            ZatcaConfig currentConfig
    ) {
        Runnable updateAction = () -> {
            ZatcaConfig cfg = configRepository.findByCompanyIdForUpdate(companyId).orElse(currentConfig);
            cfg.setIcvCounter(icv);
            cfg.setLastInvoiceHash(hash);
            configRepository.save(cfg);

            Invoice inv = invoiceRepository.findByCompanyIdAndIdForUpdate(companyId, invoiceId).orElse(currentInvoice);
            inv.setZatcaUuid(uuid);
            inv.setZatcaIcv(icv);
            inv.setZatcaPrevHash(prevHash);
            inv.setZatcaHash(hash);
            inv.setZatcaSignedXml(signedXml);
            inv.setZatcaStatus(ZatcaStatus.PENDING_RECONCILIATION);
            inv.setZatcaError(errorMsg);
            inv.setZatcaSubmittedAt(submittedAt);
            invoiceRepository.save(inv);
        };

        if (transactionManager != null) {
            TransactionTemplate requiresNew = new TransactionTemplate(transactionManager);
            requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            requiresNew.executeWithoutResult(status -> updateAction.run());
        } else {
            updateAction.run();
        }
    }

    private static String scale2(BigDecimal val) {
        return (val != null ? val : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
