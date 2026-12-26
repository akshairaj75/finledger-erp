package com.backend.finledger.zatca.signing;

import org.apache.xml.security.Init;
import org.apache.xml.security.c14n.Canonicalizer;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.springframework.stereotype.Service;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import com.backend.finledger.zatca.xml.ZatcaUblXmlBuilder;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Security;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Canonicalizes UBL 2.1 XML using C14N 1.1 (excluding UBLExtensions, Signature, QR),
 * computes the SHA-256 invoice hash, signs with secp256k1 ECDSA, and embeds XAdES-BES into ext:UBLExtensions.
 */
@Service
public class ZatcaXmlSigner {

    private static final String NS_SIG = "urn:oasis:names:specification:ubl:schema:xsd:CommonSignatureComponents-2";
    private static final String NS_SAC = "urn:oasis:names:specification:ubl:schema:xsd:SignatureAggregateComponents-2";
    private static final String NS_SBC = "urn:oasis:names:specification:ubl:schema:xsd:SignatureBasicComponents-2";
    private static final String NS_DS = "http://www.w3.org/2000/09/xmldsig#";
    private static final String NS_XADES = "http://uri.etsi.org/01903/v1.3.2#";
    private static final DateTimeFormatter XADES_SIGNING_TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

    static {
        Init.init();
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    public record SignedXmlResult(
            String signedXml,
            String invoiceHashBase64,
            String signatureBase64,
            byte[] signatureBytes
    ) {}

    /**
     * Computes the ZATCA Base64 SHA-256 hash of the UBL XML after removing
     * UBLExtensions, Signature, and QR AdditionalDocumentReference, and canonicalizing with C14N 1.1.
     */
    public String computeInvoiceHashBase64(String ublXml) {
        try {
            Document doc = parseXml(ublXml);
            Document cloned = (Document) doc.cloneNode(true);
            removeExcludedElements(cloned);

            Canonicalizer c14n = Canonicalizer.getInstance(Canonicalizer.ALGO_ID_C14N11_OMIT_COMMENTS);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            c14n.canonicalizeSubtree(cloned.getDocumentElement(), baos);

            byte[] sha256 = MessageDigest.getInstance("SHA-256").digest(baos.toByteArray());
            return Base64.getEncoder().encodeToString(sha256);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to compute ZATCA C14N 1.1 invoice hash", ex);
        }
    }

    /**
     * Signs the UBL XML with the tenant's secp256k1 private key and embeds the XAdES-BES signature
     * and X.509 certificate into ext:UBLExtensions.
     */
    public SignedXmlResult signXml(String ublXml, PrivateKey privateKey, X509Certificate certificate) {
        try {
            String invoiceHashBase64 = computeInvoiceHashBase64(ublXml);
            byte[] hashBytes = Base64.getDecoder().decode(invoiceHashBase64);

            Signature signer = Signature.getInstance("NONEwithECDSA", BouncyCastleProvider.PROVIDER_NAME);
            signer.initSign(privateKey);
            signer.update(hashBytes);
            byte[] sigBytes = signer.sign();
            String sigBase64 = Base64.getEncoder().encodeToString(sigBytes);

            Document doc = parseXml(ublXml);
            embedXadesSignature(doc, invoiceHashBase64, sigBase64, certificate);
            String signedXml = toXmlString(doc);

            return new SignedXmlResult(signedXml, invoiceHashBase64, sigBase64, sigBytes);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign ZATCA UBL XML", ex);
        }
    }

    /**
     * Replaces the QR_PLACEHOLDER in the UBL XML with the Base64 TLV QR payload.
     */
    public String embedQrCode(String xml, String qrBase64) {
        try {
            Document doc = parseXml(xml);
            NodeList refs = doc.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CAC, "AdditionalDocumentReference");
            for (int i = 0; i < refs.getLength(); i++) {
                Element ref = (Element) refs.item(i);
                NodeList ids = ref.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CBC, "ID");
                if (ids.getLength() > 0 && "QR".equals(ids.item(0).getTextContent())) {
                    NodeList bins = ref.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CBC, "EmbeddedDocumentBinaryObject");
                    if (bins.getLength() > 0) {
                        bins.item(0).setTextContent(qrBase64);
                    }
                }
            }
            return toXmlString(doc);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to embed QR code into UBL XML", ex);
        }
    }

    private void removeExcludedElements(Document doc) {
        removeByTagNs(doc, ZatcaUblXmlBuilder.NS_EXT, "UBLExtensions");
        removeByTagNs(doc, ZatcaUblXmlBuilder.NS_CAC, "Signature");

        NodeList refs = doc.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CAC, "AdditionalDocumentReference");
        for (int i = refs.getLength() - 1; i >= 0; i--) {
            Element ref = (Element) refs.item(i);
            NodeList ids = ref.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_CBC, "ID");
            if (ids.getLength() > 0 && "QR".equals(ids.item(0).getTextContent())) {
                Node parent = ref.getParentNode();
                if (parent != null) {
                    parent.removeChild(ref);
                }
            }
        }
    }

    private static void removeByTagNs(Document doc, String ns, String localName) {
        NodeList list = doc.getElementsByTagNameNS(ns, localName);
        for (int i = list.getLength() - 1; i >= 0; i--) {
            Node n = list.item(i);
            if (n.getParentNode() != null) {
                n.getParentNode().removeChild(n);
            }
        }
    }

    private void embedXadesSignature(
            Document doc,
            String invoiceHashBase64,
            String sigBase64,
            X509Certificate certificate
    ) throws Exception {
        NodeList extContents = doc.getElementsByTagNameNS(ZatcaUblXmlBuilder.NS_EXT, "ExtensionContent");
        if (extContents.getLength() == 0) {
            throw new IllegalStateException("UBL XML missing ext:ExtensionContent placeholder");
        }
        Element extContent = (Element) extContents.item(0);
        while (extContent.hasChildNodes()) {
            extContent.removeChild(extContent.getFirstChild());
        }

        Element ublDocSigs = appendEl(doc, extContent, NS_SIG, "sig:UBLDocumentSignatures");
        ublDocSigs.setAttribute("xmlns:sig", NS_SIG);
        ublDocSigs.setAttribute("xmlns:sac", NS_SAC);
        ublDocSigs.setAttribute("xmlns:sbc", NS_SBC);

        Element sigInfo = appendEl(doc, ublDocSigs, NS_SAC, "sac:SignatureInformation");
        appendTextEl(doc, sigInfo, ZatcaUblXmlBuilder.NS_CBC, "cbc:ID",
                "urn:oasis:names:specification:ubl:signature:1");
        appendTextEl(doc, sigInfo, NS_SBC, "sbc:ReferencedSignatureID",
                "urn:oasis:names:specification:ubl:signature:Invoice");

        Element dsSig = appendEl(doc, sigInfo, NS_DS, "ds:Signature");
        dsSig.setAttribute("xmlns:ds", NS_DS);
        dsSig.setAttribute("Id", "signature");

        Element signedInfo = appendEl(doc, dsSig, NS_DS, "ds:SignedInfo");
        Element canonMethod = appendEl(doc, signedInfo, NS_DS, "ds:CanonicalizationMethod");
        canonMethod.setAttribute("Algorithm", "http://www.w3.org/2006/12/xml-c14n11");
        Element sigMethod = appendEl(doc, signedInfo, NS_DS, "ds:SignatureMethod");
        sigMethod.setAttribute("Algorithm", "http://www.w3.org/2001/04/xmldsig-more#ecdsa-sha256");

        Element refInv = appendEl(doc, signedInfo, NS_DS, "ds:Reference");
        refInv.setAttribute("Id", "invoiceSignedData");
        refInv.setAttribute("URI", "");

        Element transforms = appendEl(doc, refInv, NS_DS, "ds:Transforms");
        appendXpathTransform(doc, transforms, "not(//ancestor-or-self::ext:UBLExtensions)");
        appendXpathTransform(doc, transforms, "not(//ancestor-or-self::cac:Signature)");
        appendXpathTransform(doc, transforms, "not(//ancestor-or-self::cac:AdditionalDocumentReference[cbc:ID='QR'])");
        Element c14nTransform = appendEl(doc, transforms, NS_DS, "ds:Transform");
        c14nTransform.setAttribute("Algorithm", "http://www.w3.org/2006/12/xml-c14n11");

        Element digestMethod = appendEl(doc, refInv, NS_DS, "ds:DigestMethod");
        digestMethod.setAttribute("Algorithm", "http://www.w3.org/2001/04/xmlenc#sha256");
        appendTextEl(doc, refInv, NS_DS, "ds:DigestValue", invoiceHashBase64);

        Element refProps = appendEl(doc, signedInfo, NS_DS, "ds:Reference");
        refProps.setAttribute("Type", "http://www.w3.org/2000/09/xmldsig#SignatureProperties");
        refProps.setAttribute("URI", "#xadesSignedProperties");
        Element propsDigestMethod = appendEl(doc, refProps, NS_DS, "ds:DigestMethod");
        propsDigestMethod.setAttribute("Algorithm", "http://www.w3.org/2001/04/xmlenc#sha256");
        Element propsDigestValue = appendTextEl(doc, refProps, NS_DS, "ds:DigestValue", "");

        appendTextEl(doc, dsSig, NS_DS, "ds:SignatureValue", sigBase64);

        if (certificate != null) {
            Element keyInfo = appendEl(doc, dsSig, NS_DS, "ds:KeyInfo");
            Element x509Data = appendEl(doc, keyInfo, NS_DS, "ds:X509Data");
            appendTextEl(doc, x509Data, NS_DS, "ds:X509Certificate",
                    Base64.getEncoder().encodeToString(certificate.getEncoded()));
        }

        Element dsObj = appendEl(doc, dsSig, NS_DS, "ds:Object");
        Element qualProps = appendEl(doc, dsObj, NS_XADES, "xades:QualifyingProperties");
        qualProps.setAttribute("xmlns:xades", NS_XADES);
        qualProps.setAttribute("Target", "signature");

        Element signedProps = appendEl(doc, qualProps, NS_XADES, "xades:SignedProperties");
        signedProps.setAttribute("Id", "xadesSignedProperties");
        Element signedSigProps = appendEl(doc, signedProps, NS_XADES, "xades:SignedSignatureProperties");
        appendTextEl(doc, signedSigProps, NS_XADES, "xades:SigningTime",
                XADES_SIGNING_TIME_FMT.format(Instant.now()));

        if (certificate != null) {
            Element signingCert = appendEl(doc, signedSigProps, NS_XADES, "xades:SigningCertificate");
            Element certEl = appendEl(doc, signingCert, NS_XADES, "xades:Cert");
            Element certDigest = appendEl(doc, certEl, NS_XADES, "xades:CertDigest");
            Element dm = appendEl(doc, certDigest, NS_DS, "ds:DigestMethod");
            dm.setAttribute("Algorithm", "http://www.w3.org/2001/04/xmlenc#sha256");
            String certBase64 = Base64.getEncoder().encodeToString(certificate.getEncoded());
            appendTextEl(doc, certDigest, NS_DS, "ds:DigestValue",
                    sha256HexBase64(certBase64.getBytes(StandardCharsets.UTF_8)));

            Element issuerSerial = appendEl(doc, certEl, NS_XADES, "xades:IssuerSerial");
            appendTextEl(doc, issuerSerial, NS_DS, "ds:X509IssuerName",
                    formatIssuerName(certificate));
            appendTextEl(doc, issuerSerial, NS_DS, "ds:X509SerialNumber",
                    certificate.getSerialNumber().toString());
        }

        propsDigestValue.setTextContent(computeSignedPropertiesDigest(signedProps));
    }

    private static void appendXpathTransform(Document doc, Element transforms, String xpathExpr) {
        Element transform = appendEl(doc, transforms, NS_DS, "ds:Transform");
        transform.setAttribute("Algorithm", "http://www.w3.org/TR/1999/REC-xpath-19991116");
        appendTextEl(doc, transform, NS_DS, "ds:XPath", xpathExpr);
    }

    private static String computeSignedPropertiesDigest(Element signedProps) throws Exception {
        Canonicalizer c14n = Canonicalizer.getInstance(Canonicalizer.ALGO_ID_C14N_EXCL_OMIT_COMMENTS);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        c14n.canonicalizeSubtree(signedProps, baos);
        String canonical = baos.toString(StandardCharsets.UTF_8)
                .replace("\r\n", "\n")
                .replace("></ds:DigestMethod>", "/>");
        return sha256HexBase64(canonical.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256HexBase64(byte[] input) throws Exception {
        byte[] sha256 = MessageDigest.getInstance("SHA-256").digest(input);
        String hex = HexFormat.of().formatHex(sha256);
        return Base64.getEncoder().encodeToString(hex.getBytes(StandardCharsets.UTF_8));
    }

    private static String formatIssuerName(X509Certificate certificate) {
        String rfc2253 = certificate.getIssuerX500Principal().getName();
        return rfc2253.replaceAll("(?<!\\\\),\\s*", ", ");
    }

    private static Document parseXml(String xml) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
        dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        dbf.setXIncludeAware(false);
        dbf.setExpandEntityReferences(false);
        return dbf.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
    }

    private static String toXmlString(Document doc) throws Exception {
        Transformer transformer = TransformerFactory.newInstance().newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");
        StringWriter sw = new StringWriter();
        transformer.transform(new DOMSource(doc), new StreamResult(sw));
        return sw.toString();
    }

    private static Element appendEl(Document doc, Element parent, String ns, String qName) {
        Element el = doc.createElementNS(ns, qName);
        parent.appendChild(el);
        return el;
    }

    private static Element appendTextEl(Document doc, Element parent, String ns, String qName, String text) {
        Element el = appendEl(doc, parent, ns, qName);
        el.setTextContent(text != null ? text : "");
        return el;
    }
}
