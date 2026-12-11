package com.backend.finledger.zatca.csr;

import com.backend.finledger.company.entity.Company;
import com.backend.finledger.zatca.entity.ZatcaEnvironment;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.DERUTF8String;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.ExtensionsGenerator;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequestBuilder;
import org.bouncycastle.util.io.pem.PemObject;
import org.bouncycastle.util.io.pem.PemWriter;
import org.springframework.stereotype.Service;

import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Security;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.UUID;

/**
 * Generates secp256k1 ECDSA keypairs and ZATCA Phase 2 compliant PKCS#10 CSRs.
 */
@Service
public class ZatcaCsrService {

    public static final ASN1ObjectIdentifier CERT_TEMPLATE_OID =
            new ASN1ObjectIdentifier("1.3.6.1.4.1.311.20.2");
    public static final ASN1ObjectIdentifier REGISTERED_ADDRESS_OID =
            new ASN1ObjectIdentifier("2.5.4.26");

    static {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    public record CsrGenerationResult(
            String csrBase64,
            String csrPem,
            KeyPair keyPair,
            String privateKeyBase64,
            String egsSerialNumber
    ) {}

    /**
     * Generates a fresh secp256k1 keypair.
     */
    public KeyPair generateSecp256k1KeyPair() {
        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC", BouncyCastleProvider.PROVIDER_NAME);
            kpg.initialize(new ECGenParameterSpec("secp256k1"));
            return kpg.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate secp256k1 keypair", ex);
        }
    }

    /**
     * Reconstructs an EC PrivateKey from a Base64-encoded PKCS#8 private key.
     */
    public PrivateKey decodePrivateKey(String privateKeyBase64) {
        try {
            byte[] pkcs8 = Base64.getDecoder().decode(privateKeyBase64);
            KeyFactory kf = KeyFactory.getInstance("EC", BouncyCastleProvider.PROVIDER_NAME);
            return kf.generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to decode ECDSA private key", ex);
        }
    }

    /**
     * Builds a ZATCA-compliant PKCS#10 CSR for the given company and environment.
     */
    public CsrGenerationResult generateCsr(Company company, ZatcaEnvironment environment) {
        KeyPair keyPair = generateSecp256k1KeyPair();
        String egsSerial = "1-FinLedger|2-ERP|3-" + UUID.randomUUID();
        String vatTrn = nonBlankOrDefault(company.getTrn(), "300000000000003");
        String orgName = nonBlankOrDefault(company.getLegalName(), "FinLedger Company");
        String orgUnit = nonBlankOrDefault(company.getCode(), "MAIN");
        String commonName = orgUnit + "-" + vatTrn;
        String registeredAddress = buildRegisteredAddress(company);
        String businessCategory = "General Trading";

        try {
            X500Name subject = new X500NameBuilder(BCStyle.INSTANCE)
                    .addRDN(BCStyle.CN, commonName)
                    .addRDN(BCStyle.OU, orgUnit)
                    .addRDN(BCStyle.O, orgName)
                    .addRDN(BCStyle.C, "SA")
                    .build();

            X500Name sanDirName = new X500NameBuilder(BCStyle.INSTANCE)
                    .addRDN(BCStyle.SERIALNUMBER, egsSerial)
                    .addRDN(BCStyle.UID, vatTrn)
                    .addRDN(BCStyle.T, "1100")
                    .addRDN(REGISTERED_ADDRESS_OID, registeredAddress)
                    .addRDN(BCStyle.BUSINESS_CATEGORY, businessCategory)
                    .build();

            ExtensionsGenerator extGen = new ExtensionsGenerator();
            extGen.addExtension(CERT_TEMPLATE_OID, false, new DERUTF8String(resolveTemplateName(environment)));
            extGen.addExtension(
                    Extension.subjectAlternativeName,
                    false,
                    new GeneralNames(new GeneralName(GeneralName.directoryName, sanDirName))
            );

            JcaPKCS10CertificationRequestBuilder csrBuilder =
                    new JcaPKCS10CertificationRequestBuilder(subject, keyPair.getPublic());
            csrBuilder.addAttribute(PKCSObjectIdentifiers.pkcs_9_at_extensionRequest, extGen.generate());

            ContentSigner signer = new JcaContentSignerBuilder("SHA256withECDSA")
                    .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                    .build(keyPair.getPrivate());

            PKCS10CertificationRequest csr = csrBuilder.build(signer);
            String csrPem = toPem(csr.getEncoded());
            String csrBase64 = Base64.getEncoder().encodeToString(csrPem.getBytes(StandardCharsets.UTF_8));
            String privateKeyBase64 = Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded());

            return new CsrGenerationResult(csrBase64, csrPem, keyPair, privateKeyBase64, egsSerial);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to build ZATCA PKCS#10 CSR", ex);
        }
    }

    public static String resolveTemplateName(ZatcaEnvironment environment) {
        if (environment == null) {
            return "TSTZATCA-Code-Signing";
        }
        return switch (environment) {
            case SANDBOX -> "TSTZATCA-Code-Signing";
            case SIMULATION -> "PREZATCA-Code-Signing";
            case PRODUCTION -> "ZATCA-Code-Signing";
        };
    }

    private static String toPem(byte[] derBytes) throws Exception {
        StringWriter sw = new StringWriter();
        try (PemWriter pw = new PemWriter(sw)) {
            pw.writeObject(new PemObject("CERTIFICATE REQUEST", derBytes));
        }
        return sw.toString();
    }

    private static String buildRegisteredAddress(Company company) {
        String city = nonBlankOrDefault(company.getCity(), "Riyadh");
        String street = nonBlankOrDefault(company.getStreetName(), "King Fahd Rd");
        String district = nonBlankOrDefault(company.getDistrict(), "Olaya");
        return street + ", " + district + ", " + city;
    }

    private static String nonBlankOrDefault(String value, String fallback) {
        return (value != null && !value.isBlank()) ? value.trim() : fallback;
    }
}
