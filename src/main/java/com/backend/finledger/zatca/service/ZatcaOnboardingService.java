package com.backend.finledger.zatca.service;

import com.backend.finledger.common.BusinessException;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.sales.entity.Customer;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceLine;
import com.backend.finledger.tax.entity.TaxRate;
import com.backend.finledger.tax.entity.TaxType;
import com.backend.finledger.zatca.client.ZatcaApiClient;
import com.backend.finledger.zatca.client.ZatcaSubmissionResult;
import com.backend.finledger.zatca.config.ZatcaProperties;
import com.backend.finledger.zatca.crypto.ZatcaCryptoUtil;
import com.backend.finledger.zatca.csr.ZatcaCsrService;
import com.backend.finledger.zatca.entity.ZatcaConfig;
import com.backend.finledger.zatca.entity.ZatcaEnvironment;
import com.backend.finledger.zatca.qr.ZatcaTlvQrGenerator;
import com.backend.finledger.zatca.repository.ZatcaConfigRepository;
import com.backend.finledger.zatca.signing.ZatcaXmlSigner;
import com.backend.finledger.zatca.xml.ZatcaUblXmlBuilder;
import com.backend.finledger.zatca.xml.ZatcaUblXmlBuilder.ZatcaInvoiceTypeCode;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Orchestrates ZATCA Phase 2 tenant onboarding (CSR generation, Compliance CSID,
 * compliance document checks, and Production CSID exchange) and status queries.
 */
@Service
public class ZatcaOnboardingService {

    private final ZatcaConfigRepository configRepository;
    private final CompanyRepository companyRepository;
    private final ZatcaProperties properties;
    private final ZatcaCryptoUtil cryptoUtil;
    private final ZatcaCsrService csrService;
    private final ZatcaUblXmlBuilder xmlBuilder;
    private final ZatcaXmlSigner xmlSigner;
    private final ZatcaTlvQrGenerator qrGenerator;
    private final ZatcaApiClient apiClient;

    public record ZatcaStatusResponse(
            ZatcaEnvironment environment,
            boolean complianceOnboarded,
            boolean productionOnboarded,
            Long icvCounter,
            Instant onboardedAt,
            Instant csidExpiresAt,
            boolean expiringSoon
    ) {}

    public ZatcaOnboardingService(
            ZatcaConfigRepository configRepository,
            CompanyRepository companyRepository,
            ZatcaProperties properties,
            ZatcaCryptoUtil cryptoUtil,
            ZatcaCsrService csrService,
            ZatcaUblXmlBuilder xmlBuilder,
            ZatcaXmlSigner xmlSigner,
            ZatcaTlvQrGenerator qrGenerator,
            ZatcaApiClient apiClient
    ) {
        this.configRepository = configRepository;
        this.companyRepository = companyRepository;
        this.properties = properties;
        this.cryptoUtil = cryptoUtil;
        this.csrService = csrService;
        this.xmlBuilder = xmlBuilder;
        this.xmlSigner = xmlSigner;
        this.qrGenerator = qrGenerator;
        this.apiClient = apiClient;
    }

    @Transactional
    public ZatcaStatusResponse onboard(Long companyId, String otp) {
        return onboard(companyId, otp, null);
    }

    @Transactional
    public ZatcaStatusResponse onboard(Long companyId, String otp, ZatcaEnvironment requestedEnv) {
        if (otp == null || otp.isBlank()) {
            throw new BusinessException("ZATCA_OTP_REQUIRED", "ZATCA OTP is required for onboarding");
        }
        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new BusinessException("COMPANY_NOT_FOUND", "Company not found: " + companyId));

        ZatcaConfig config = configRepository.findByCompanyIdForUpdate(companyId)
                .orElseGet(() -> {
                    ZatcaConfig c = new ZatcaConfig();
                    c.setCompanyId(companyId);
                    c.setEnvironment(null);
                    return c;
                });

        ZatcaEnvironment env = requestedEnv != null
                ? requestedEnv
                : (config.getEnvironment() != null ? config.getEnvironment() : properties.getEnvironment());

        if (env == ZatcaEnvironment.PRODUCTION) {
            String key = properties.getEncryptionKey();
            if (key == null || key.isBlank() || ZatcaProperties.DEFAULT_PLACEHOLDER_KEY.equals(key.trim())) {
                throw new BusinessException("ZATCA_ENCRYPTION_KEY_REQUIRED",
                        "finledger.zatca.encryption-key must be set to a strong non-default secret for PRODUCTION");
            }
        }

        if (config.getId() != null && config.getEnvironment() != null && config.getEnvironment() != env) {
            config.setIcvCounter(0L);
            config.setLastInvoiceHash(ZatcaConfig.INITIAL_PIH);
        }
        config.setEnvironment(env);

        ZatcaCsrService.CsrGenerationResult csrResult = csrService.generateCsr(company, env);
        config.setCsr(csrResult.csrPem());
        config.setPrivateKeyEncrypted(cryptoUtil.encrypt(csrResult.privateKeyBase64()));

        ZatcaApiClient.CsidResponse complianceResp = apiClient.requestComplianceCsid(
                env, otp.trim(), csrResult.csrBase64());
        config.setComplianceCsid(complianceResp.binarySecurityToken());
        config.setComplianceSecret(complianceResp.secret());

        X509Certificate complianceCert = decodeCertificate(complianceResp.binarySecurityToken());
        runComplianceChecks(env, config, company, csrResult, complianceCert);

        ZatcaApiClient.CsidResponse prodResp = apiClient.requestProductionCsid(
                env,
                complianceResp.binarySecurityToken(),
                complianceResp.secret(),
                complianceResp.requestId()
        );
        config.setProductionCsid(prodResp.binarySecurityToken());
        config.setProductionSecret(prodResp.secret());
        config.setOnboardedAt(Instant.now());

        ZatcaConfig saved = configRepository.save(config);
        return toStatusResponse(saved);
    }

    @Transactional(readOnly = true)
    public ZatcaStatusResponse getStatus(Long companyId) {
        return configRepository.findByCompanyId(companyId)
                .map(this::toStatusResponse)
                .orElseGet(() -> new ZatcaStatusResponse(
                        properties.getEnvironment(),
                        false,
                        false,
                        0L,
                        null,
                        null,
                        false
                ));
    }

    @Transactional
    public ZatcaStatusResponse renewCsid(Long companyId, String otp) {
        if (otp == null || otp.isBlank()) {
            throw new BusinessException("ZATCA_OTP_REQUIRED", "ZATCA OTP is required for CSID renewal");
        }
        ZatcaConfig config = configRepository.findByCompanyIdForUpdate(companyId)
                .orElseThrow(() -> new BusinessException("ZATCA_NOT_ONBOARDED",
                        "Company is not onboarded with ZATCA"));
        if (config.getProductionCsid() == null || config.getProductionCsid().isBlank()
                || config.getProductionSecret() == null || config.getProductionSecret().isBlank()) {
            throw new BusinessException("ZATCA_NOT_ONBOARDED",
                    "Production CSID is missing; complete initial onboarding first");
        }
        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new BusinessException("COMPANY_NOT_FOUND", "Company not found: " + companyId));

        ZatcaEnvironment env = config.getEnvironment() != null ? config.getEnvironment() : properties.getEnvironment();
        ZatcaCsrService.CsrGenerationResult csrResult = csrService.generateCsr(company, env);

        ZatcaApiClient.CsidResponse renewed = apiClient.renewProductionCsid(
                env,
                config.getProductionCsid(),
                config.getProductionSecret(),
                otp.trim(),
                csrResult.csrBase64()
        );

        config.setCsr(csrResult.csrPem());
        config.setPrivateKeyEncrypted(cryptoUtil.encrypt(csrResult.privateKeyBase64()));
        config.setProductionCsid(renewed.binarySecurityToken());
        config.setProductionSecret(renewed.secret());
        config.setOnboardedAt(Instant.now());

        // Preserve icvCounter and lastInvoiceHash so the hash chain continues uninterrupted.
        ZatcaConfig saved = configRepository.save(config);
        return toStatusResponse(saved);
    }

    private void runComplianceChecks(
            ZatcaEnvironment env,
            ZatcaConfig config,
            Company company,
            ZatcaCsrService.CsrGenerationResult csrResult,
            X509Certificate cert
    ) {
        Customer b2bCustomer = buildSampleCustomer(true);
        Customer b2cCustomer = buildSampleCustomer(false);

        ZatcaInvoiceTypeCode[] docTypes = {
                ZatcaInvoiceTypeCode.INVOICE,
                ZatcaInvoiceTypeCode.CREDIT_NOTE,
                ZatcaInvoiceTypeCode.DEBIT_NOTE
        };

        long sampleIcv = 1L;
        String pih = ZatcaConfig.INITIAL_PIH;

        for (Customer customer : new Customer[]{b2bCustomer, b2cCustomer}) {
            for (ZatcaInvoiceTypeCode docType : docTypes) {
                Invoice sampleInv = buildSampleInvoice(company, docType, sampleIcv);
                TaxRate vat15 = new TaxRate(company.getId(), "VAT15", "Standard VAT 15%",
                        new BigDecimal("15.00"), TaxType.STANDARD);
                vat15.setId(1L);

                String xml = xmlBuilder.buildInvoiceXml(
                        sampleInv, docType, company, customer, Map.of(1L, vat15), sampleIcv, pih);
                ZatcaXmlSigner.SignedXmlResult signed = xmlSigner.signXml(
                        xml, csrResult.keyPair().getPrivate(), cert);

                boolean isSimplified = customer.getTrn() == null || customer.getTrn().isBlank();
                String timestampIso = ZatcaUblXmlBuilder.extractIssueTimestamp(xml);
                byte[] pubKeyBytes = cert != null ? cert.getPublicKey().getEncoded() : csrResult.keyPair().getPublic().getEncoded();
                byte[] caSigBytes = cert != null ? cert.getSignature() : new byte[0];

                String qrBase64 = qrGenerator.generateQrBase64(new ZatcaTlvQrGenerator.TlvQrInput(
                        company.getLegalName().trim(),
                        company.getTrn().trim(),
                        timestampIso,
                        "115.00",
                        "15.00",
                        signed.invoiceHashBase64(),
                        signed.signatureBase64(),
                        pubKeyBytes,
                        caSigBytes,
                        isSimplified
                ));

                String signedXmlWithQr = xmlSigner.embedQrCode(signed.signedXml(), qrBase64);
                if (signedXmlWithQr.contains("QR_PLACEHOLDER")) {
                    throw new IllegalStateException("ZATCA XML still contains QR_PLACEHOLDER before submission");
                }

                String xmlBase64 = Base64.getEncoder().encodeToString(
                        signedXmlWithQr.getBytes(StandardCharsets.UTF_8));
                ZatcaSubmissionResult res = apiClient.submitComplianceInvoice(
                        env,
                        config.getComplianceCsid(),
                        config.getComplianceSecret(),
                        signed.invoiceHashBase64(),
                        sampleInv.getZatcaUuid(),
                        xmlBase64
                );
                if (!res.isSuccess()) {
                    throw new BusinessException("ZATCA_COMPLIANCE_FAILED",
                            "Compliance check failed for " + docType.getCode() + ": " + res.errorMessages());
                }
                pih = signed.invoiceHashBase64();
                sampleIcv++;
            }
        }
    }

    private static Invoice buildSampleInvoice(Company company, ZatcaInvoiceTypeCode docType, long icv) {
        Invoice inv = new Invoice();
        inv.setCompanyId(company.getId());
        inv.setInvoiceNo("COMP-" + docType.getCode() + "-" + icv);
        if (docType == ZatcaInvoiceTypeCode.CREDIT_NOTE || docType == ZatcaInvoiceTypeCode.DEBIT_NOTE) {
            inv.setOriginalInvoiceNo("COMP-388-1");
        }
        inv.setZatcaUuid(UUID.randomUUID().toString());
        inv.setInvoiceDate(LocalDate.now());
        inv.setDueDate(LocalDate.now());
        inv.setCurrencyCode("SAR");
        inv.setSubtotal(new BigDecimal("100.00"));
        inv.setDiscountTotal(BigDecimal.ZERO);
        inv.setTaxTotal(new BigDecimal("15.00"));
        inv.setTotal(new BigDecimal("115.00"));

        InvoiceLine line = new InvoiceLine();
        line.setLineNo((short) 1);
        line.setDescription("Compliance Sample Item");
        line.setQuantity(BigDecimal.ONE);
        line.setUnitPrice(new BigDecimal("100.00"));
        line.setTaxRateId(1L);
        line.setTaxAmount(new BigDecimal("15.00"));
        line.setLineTotal(new BigDecimal("115.00"));
        inv.setLines(List.of(line));
        return inv;
    }

    private static Customer buildSampleCustomer(boolean b2b) {
        Customer c = new Customer();
        c.setName(b2b ? "Sample B2B Buyer" : "Walk-in Customer");
        c.setCountryCode("SA");
        if (b2b) {
            c.setTrn("300000000000003");
            c.setStreetName("King Abdullah Rd");
            c.setBuildingNumber("4321");
            c.setDistrict("Al Muruj");
            c.setCity("Riyadh");
            c.setPostalCode("12281");
        }
        return c;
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

    private ZatcaStatusResponse toStatusResponse(ZatcaConfig config) {
        Instant expiresAt = null;
        boolean expiringSoon = false;
        X509Certificate prodCert = decodeCertificate(config.getProductionCsid());
        if (prodCert != null && prodCert.getNotAfter() != null) {
            expiresAt = prodCert.getNotAfter().toInstant();
            expiringSoon = expiresAt.isBefore(Instant.now().plusSeconds(30L * 24 * 60 * 60));
        }
        return new ZatcaStatusResponse(
                config.getEnvironment(),
                config.getComplianceCsid() != null && !config.getComplianceCsid().isBlank(),
                config.getProductionCsid() != null && !config.getProductionCsid().isBlank(),
                config.getIcvCounter(),
                config.getOnboardedAt(),
                expiresAt,
                expiringSoon
        );
    }
}
