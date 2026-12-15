package com.backend.finledger.zatca.xml;

import com.backend.finledger.company.entity.Company;
import com.backend.finledger.sales.entity.Customer;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceDocType;
import com.backend.finledger.sales.entity.InvoiceLine;
import com.backend.finledger.sales.entity.ZatcaInvoiceType;
import com.backend.finledger.tax.entity.TaxRate;
import com.backend.finledger.tax.entity.TaxType;
import org.springframework.stereotype.Service;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Builds ZATCA Phase 2 UBL 2.1 XML documents (Standard 0100000 and Simplified 0200000)
 * for Tax Invoices (388), Credit Notes (381), and Debit Notes (383).
 */
@Service
public class ZatcaUblXmlBuilder {

    public static final String NS_INVOICE = "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2";
    public static final String NS_CAC = "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2";
    public static final String NS_CBC = "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2";
    public static final String NS_EXT = "urn:oasis:names:specification:ubl:schema:xsd:CommonExtensionComponents-2";
    public static final String DEFAULT_SANDBOX_TRN = "399999999900003";

    public enum ZatcaInvoiceTypeCode {
        INVOICE("388"),
        CREDIT_NOTE("381"),
        DEBIT_NOTE("383");

        private final String code;

        ZatcaInvoiceTypeCode(String code) {
            this.code = code;
        }

        public String getCode() {
            return code;
        }
    }

    public String buildInvoiceXml(
            Invoice invoice,
            Company company,
            Customer customer,
            Map<Long, TaxRate> taxRatesById,
            long icv,
            String pihBase64
    ) {
        return buildInvoiceXml(invoice, resolveTypeCode(invoice), company, customer, taxRatesById, icv, pihBase64);
    }

    public String buildInvoiceXml(
            Invoice invoice,
            ZatcaInvoiceTypeCode typeCode,
            Company company,
            Customer customer,
            Map<Long, TaxRate> taxRatesById,
            long icv,
            String pihBase64
    ) {
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            Document doc = dbf.newDocumentBuilder().newDocument();

            Element root = doc.createElementNS(NS_INVOICE, "Invoice");
            root.setAttribute("xmlns:cac", NS_CAC);
            root.setAttribute("xmlns:cbc", NS_CBC);
            root.setAttribute("xmlns:ext", NS_EXT);
            doc.appendChild(root);

            boolean isStandardB2B = resolveIsStandardB2B(invoice, customer);
            String subType = isStandardB2B ? "0100000" : "0200000";
            String currency = nonBlank(invoice.getCurrencyCode(), "SAR");
            String uuid = nonBlank(invoice.getZatcaUuid(), UUID.randomUUID().toString());
            LocalDate issueDate = invoice.getInvoiceDate() != null ? invoice.getInvoiceDate() : LocalDate.now();
            String issueTime = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));

            // 1. UBL Extensions placeholder (populated by ZatcaXmlSigner)
            Element ublExtensions = appendEl(doc, root, NS_EXT, "ext:UBLExtensions");
            Element ublExtension = appendEl(doc, ublExtensions, NS_EXT, "ext:UBLExtension");
            appendTextEl(doc, ublExtension, NS_EXT, "ext:ExtensionURI",
                    "urn:oasis:names:specification:ubl:dsig:enveloped:xades");
            appendEl(doc, ublExtension, NS_EXT, "ext:ExtensionContent");

            // 2. Header metadata
            appendTextEl(doc, root, NS_CBC, "cbc:ProfileID", "reporting:1.0");
            appendTextEl(doc, root, NS_CBC, "cbc:ID", nonBlank(invoice.getInvoiceNo(), "INV-0001"));
            appendTextEl(doc, root, NS_CBC, "cbc:UUID", uuid);
            appendTextEl(doc, root, NS_CBC, "cbc:IssueDate", issueDate.toString());
            appendTextEl(doc, root, NS_CBC, "cbc:IssueTime", issueTime);

            Element typeCodeEl = appendTextEl(doc, root, NS_CBC, "cbc:InvoiceTypeCode", typeCode.getCode());
            typeCodeEl.setAttribute("name", subType);

            appendTextEl(doc, root, NS_CBC, "cbc:DocumentCurrencyCode", currency);
            appendTextEl(doc, root, NS_CBC, "cbc:TaxCurrencyCode", "SAR");

        if (typeCode == ZatcaInvoiceTypeCode.CREDIT_NOTE || typeCode == ZatcaInvoiceTypeCode.DEBIT_NOTE) {
            Element billingRef = appendEl(doc, root, NS_CAC, "cac:BillingReference");
            Element invDocRef = appendEl(doc, billingRef, NS_CAC, "cac:InvoiceDocumentReference");
            String refNo = nonBlank(invoice.getOriginalInvoiceNo(), invoice.getInvoiceNo());
            appendTextEl(doc, invDocRef, NS_CBC, "cbc:ID", nonBlank(refNo, "REF-0001"));
        }

            // 3. ICV, PIH, QR AdditionalDocumentReference
            Element icvRef = appendEl(doc, root, NS_CAC, "cac:AdditionalDocumentReference");
            appendTextEl(doc, icvRef, NS_CBC, "cbc:ID", "ICV");
            appendTextEl(doc, icvRef, NS_CBC, "cbc:UUID", String.valueOf(icv));

            Element pihRef = appendEl(doc, root, NS_CAC, "cac:AdditionalDocumentReference");
            appendTextEl(doc, pihRef, NS_CBC, "cbc:ID", "PIH");
            Element pihAtt = appendEl(doc, pihRef, NS_CAC, "cac:Attachment");
            Element pihBin = appendTextEl(doc, pihAtt, NS_CBC, "cbc:EmbeddedDocumentBinaryObject",
                    nonBlank(pihBase64, ""));
            pihBin.setAttribute("mimeCode", "text/plain");

            Element qrRef = appendEl(doc, root, NS_CAC, "cac:AdditionalDocumentReference");
            appendTextEl(doc, qrRef, NS_CBC, "cbc:ID", "QR");
            Element qrAtt = appendEl(doc, qrRef, NS_CAC, "cac:Attachment");
            Element qrBin = appendTextEl(doc, qrAtt, NS_CBC, "cbc:EmbeddedDocumentBinaryObject", "QR_PLACEHOLDER");
            qrBin.setAttribute("mimeCode", "text/plain");

            // 4. Signature placeholder (excluded during C14N hash, populated during signing)
            Element sig = appendEl(doc, root, NS_CAC, "cac:Signature");
            appendTextEl(doc, sig, NS_CBC, "cbc:ID", "urn:oasis:names:specification:ubl:signature:Invoice");
            appendTextEl(doc, sig, NS_CBC, "cbc:SignatureMethod",
                    "urn:oasis:names:specification:ubl:dsig:enveloped:xades");

            // 5. Supplier (Company)
            appendSupplierParty(doc, root, company);

            // 6. Customer
            appendCustomerParty(doc, root, customer, isStandardB2B);

            // 7. Delivery & PaymentMeans
            Element delivery = appendEl(doc, root, NS_CAC, "cac:Delivery");
            appendTextEl(doc, delivery, NS_CBC, "cbc:ActualDeliveryDate", issueDate.toString());

            Element paymentMeans = appendEl(doc, root, NS_CAC, "cac:PaymentMeans");
            appendTextEl(doc, paymentMeans, NS_CBC, "cbc:PaymentMeansCode", "10");
            if (typeCode == ZatcaInvoiceTypeCode.CREDIT_NOTE || typeCode == ZatcaInvoiceTypeCode.DEBIT_NOTE) {
                String note = nonBlank(invoice.getReturnReason(), nonBlank(invoice.getNotes(), "Sales return / adjustment"));
                appendTextEl(doc, paymentMeans, NS_CBC, "cbc:InstructionNote", note);
            }

            // 8. TaxTotal & Subtotals grouped by ZATCA tax category
            List<InvoiceLine> lines = invoice.getLines() != null ? invoice.getLines() : List.of();
            Map<String, TaxSubtotalBucket> buckets = aggregateTaxBuckets(lines, taxRatesById);

            BigDecimal totalTax = scale2(invoice.getTaxTotal());
            Element taxTotalSummary = appendEl(doc, root, NS_CAC, "cac:TaxTotal");
            Element taxAmtSummary = appendTextEl(doc, taxTotalSummary, NS_CBC, "cbc:TaxAmount", totalTax.toPlainString());
            taxAmtSummary.setAttribute("currencyID", currency);

            Element taxTotal = appendEl(doc, root, NS_CAC, "cac:TaxTotal");
            Element taxAmt = appendTextEl(doc, taxTotal, NS_CBC, "cbc:TaxAmount", totalTax.toPlainString());
            taxAmt.setAttribute("currencyID", currency);

            for (TaxSubtotalBucket bucket : buckets.values()) {
                Element subtotalEl = appendEl(doc, taxTotal, NS_CAC, "cac:TaxSubtotal");
                Element taxableEl = appendTextEl(doc, subtotalEl, NS_CBC, "cbc:TaxableAmount",
                        scale2(bucket.taxableAmount).toPlainString());
                taxableEl.setAttribute("currencyID", currency);
                Element subTaxEl = appendTextEl(doc, subtotalEl, NS_CBC, "cbc:TaxAmount",
                        scale2(bucket.taxAmount).toPlainString());
                subTaxEl.setAttribute("currencyID", currency);

                Element taxCat = appendEl(doc, subtotalEl, NS_CAC, "cac:TaxCategory");
                appendTextEl(doc, taxCat, NS_CBC, "cbc:ID", bucket.categoryCode);
                appendTextEl(doc, taxCat, NS_CBC, "cbc:Percent", scale2(bucket.percent).toPlainString());
                if (!"S".equals(bucket.categoryCode)) {
                    appendTextEl(doc, taxCat, NS_CBC, "cbc:TaxExemptionReasonCode", bucket.exemptionCode);
                    appendTextEl(doc, taxCat, NS_CBC, "cbc:TaxExemptionReason", bucket.exemptionReason);
                }
                Element scheme = appendEl(doc, taxCat, NS_CAC, "cac:TaxScheme");
                appendTextEl(doc, scheme, NS_CBC, "cbc:ID", "VAT");
            }

            // 9. LegalMonetaryTotal
            BigDecimal subtotal = scale2(invoice.getSubtotal());
            BigDecimal discount = scale2(invoice.getDiscountTotal());
            BigDecimal taxExclusive = subtotal.subtract(discount).setScale(2, RoundingMode.HALF_UP);
            BigDecimal taxInclusive = scale2(invoice.getTotal());

            Element monetary = appendEl(doc, root, NS_CAC, "cac:LegalMonetaryTotal");
            appendAmountEl(doc, monetary, "cbc:LineExtensionAmount", subtotal, currency);
            appendAmountEl(doc, monetary, "cbc:TaxExclusiveAmount", taxExclusive, currency);
            appendAmountEl(doc, monetary, "cbc:TaxInclusiveAmount", taxInclusive, currency);
            appendAmountEl(doc, monetary, "cbc:AllowanceTotalAmount", discount, currency);
            appendAmountEl(doc, monetary, "cbc:PayableAmount", taxInclusive, currency);

            // 10. InvoiceLines
            int idx = 1;
            for (InvoiceLine line : lines) {
                TaxRate rate = line.getTaxRateId() != null ? taxRatesById.get(line.getTaxRateId()) : null;
                appendInvoiceLine(doc, root, line, idx++, rate, currency);
            }

            return toXmlString(doc);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to build ZATCA UBL 2.1 XML", ex);
        }
    }

    public static boolean resolveIsStandardB2B(Invoice invoice, Customer customer) {
        if (invoice != null && invoice.getZatcaInvoiceType() != null) {
            return invoice.getZatcaInvoiceType() == ZatcaInvoiceType.STANDARD;
        }
        return customer != null && customer.getTrn() != null && !customer.getTrn().isBlank();
    }

    public static ZatcaInvoiceTypeCode resolveTypeCode(Invoice invoice) {
        if (invoice != null && invoice.getDocType() == InvoiceDocType.CREDIT_NOTE) {
            return ZatcaInvoiceTypeCode.CREDIT_NOTE;
        }
        return ZatcaInvoiceTypeCode.INVOICE;
    }

    /**
     * Extracts the combined ISO-8601 issue timestamp ({@code yyyy-MM-ddTHH:mm:ss}) from the
     * {@code cbc:IssueDate} and {@code cbc:IssueTime} elements of a built UBL XML document
     * so QR Tag 3 (KSA-25) matches the XML issue timestamp verbatim.
     */
    public static String extractIssueTimestamp(String ublXml) {
        if (ublXml != null && !ublXml.isBlank()) {
            try {
                DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
                dbf.setNamespaceAware(true);
                Document doc = dbf.newDocumentBuilder().parse(new InputSource(new StringReader(ublXml)));
                NodeList dates = doc.getElementsByTagNameNS(NS_CBC, "IssueDate");
                NodeList times = doc.getElementsByTagNameNS(NS_CBC, "IssueTime");
                if (dates.getLength() > 0 && times.getLength() > 0) {
                    String date = dates.item(0).getTextContent().trim();
                    String time = times.item(0).getTextContent().trim();
                    if (!date.isEmpty() && !time.isEmpty()) {
                        return date + "T" + time;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")
                .withZone(ZoneOffset.UTC)
                .format(Instant.now());
    }

    public static String mapTaxCategoryCode(TaxType taxType) {
        if (taxType == null) {
            return "S";
        }
        return switch (taxType) {
            case STANDARD -> "S";
            case ZERO -> "Z";
            case EXEMPT -> "E";
            case OUT_OF_SCOPE -> "O";
        };
    }

    private void appendSupplierParty(Document doc, Element root, Company company) {
        Element supplier = appendEl(doc, root, NS_CAC, "cac:AccountingSupplierParty");
        Element party = appendEl(doc, supplier, NS_CAC, "cac:Party");

        Element partyId = appendEl(doc, party, NS_CAC, "cac:PartyIdentification");
        Element idEl = appendTextEl(doc, partyId, NS_CBC, "cbc:ID",
                nonBlank(company != null ? company.getCrNumber() : null, "1010010000"));
        idEl.setAttribute("schemeID", "CRN");

        Element postal = appendEl(doc, party, NS_CAC, "cac:PostalAddress");
        appendTextEl(doc, postal, NS_CBC, "cbc:StreetName",
                nonBlank(company != null ? company.getStreetName() : null, "King Fahd Rd"));
        appendTextEl(doc, postal, NS_CBC, "cbc:BuildingNumber",
                nonBlank(company != null ? company.getBuildingNumber() : null, "1234"));
        appendTextEl(doc, postal, NS_CBC, "cbc:CitySubdivisionName",
                nonBlank(company != null ? company.getDistrict() : null, "Olaya"));
        appendTextEl(doc, postal, NS_CBC, "cbc:CityName",
                nonBlank(company != null ? company.getCity() : null, "Riyadh"));
        appendTextEl(doc, postal, NS_CBC, "cbc:PostalZone",
                nonBlank(company != null ? company.getPostalCode() : null, "12345"));
        Element country = appendEl(doc, postal, NS_CAC, "cac:Country");
        appendTextEl(doc, country, NS_CBC, "cbc:IdentificationCode",
                nonBlank(company != null ? company.getCountryCode() : null, "SA"));

        Element taxSchemeWrap = appendEl(doc, party, NS_CAC, "cac:PartyTaxScheme");
        appendTextEl(doc, taxSchemeWrap, NS_CBC, "cbc:CompanyID",
                nonBlank(company != null ? company.getTrn() : null, DEFAULT_SANDBOX_TRN));
        Element scheme = appendEl(doc, taxSchemeWrap, NS_CAC, "cac:TaxScheme");
        appendTextEl(doc, scheme, NS_CBC, "cbc:ID", "VAT");

        Element legal = appendEl(doc, party, NS_CAC, "cac:PartyLegalEntity");
        appendTextEl(doc, legal, NS_CBC, "cbc:RegistrationName",
                nonBlank(company != null ? company.getLegalName() : null, "FinLedger Seller"));
    }

    private void appendCustomerParty(Document doc, Element root, Customer customer, boolean isStandardB2B) {
        Element custParty = appendEl(doc, root, NS_CAC, "cac:AccountingCustomerParty");
        Element party = appendEl(doc, custParty, NS_CAC, "cac:Party");

        if (isStandardB2B) {
            Element postal = appendEl(doc, party, NS_CAC, "cac:PostalAddress");
            appendTextEl(doc, postal, NS_CBC, "cbc:StreetName", nonBlank(customer.getStreetName(), "N/A"));
            appendTextEl(doc, postal, NS_CBC, "cbc:BuildingNumber", nonBlank(customer.getBuildingNumber(), "0000"));
            appendTextEl(doc, postal, NS_CBC, "cbc:CitySubdivisionName", nonBlank(customer.getDistrict(), "N/A"));
            appendTextEl(doc, postal, NS_CBC, "cbc:CityName", nonBlank(customer.getCity(), "Riyadh"));
            appendTextEl(doc, postal, NS_CBC, "cbc:PostalZone", nonBlank(customer.getPostalCode(), "00000"));
            Element country = appendEl(doc, postal, NS_CAC, "cac:Country");
            appendTextEl(doc, country, NS_CBC, "cbc:IdentificationCode", nonBlank(customer.getCountryCode(), "SA"));

            Element taxSchemeWrap = appendEl(doc, party, NS_CAC, "cac:PartyTaxScheme");
            appendTextEl(doc, taxSchemeWrap, NS_CBC, "cbc:CompanyID", customer.getTrn().trim());
            Element scheme = appendEl(doc, taxSchemeWrap, NS_CAC, "cac:TaxScheme");
            appendTextEl(doc, scheme, NS_CBC, "cbc:ID", "VAT");
        } else {
            Element postal = appendEl(doc, party, NS_CAC, "cac:PostalAddress");
            Element country = appendEl(doc, postal, NS_CAC, "cac:Country");
            appendTextEl(doc, country, NS_CBC, "cbc:IdentificationCode",
                    nonBlank(customer != null ? customer.getCountryCode() : null, "SA"));
        }

        Element legal = appendEl(doc, party, NS_CAC, "cac:PartyLegalEntity");
        appendTextEl(doc, legal, NS_CBC, "cbc:RegistrationName",
                nonBlank(customer != null ? customer.getName() : null, "Walk-in Customer"));
    }

    private void appendInvoiceLine(
            Document doc,
            Element root,
            InvoiceLine line,
            int index,
            TaxRate rate,
            String currency
    ) {
        Element invLine = appendEl(doc, root, NS_CAC, "cac:InvoiceLine");
        String lineId = line.getLineNo() != null ? String.valueOf(line.getLineNo()) : String.valueOf(index);
        appendTextEl(doc, invLine, NS_CBC, "cbc:ID", lineId);

        BigDecimal qty = line.getQuantity() != null ? line.getQuantity() : BigDecimal.ONE;
        Element qtyEl = appendTextEl(doc, invLine, NS_CBC, "cbc:InvoicedQuantity",
                qty.stripTrailingZeros().toPlainString());
        qtyEl.setAttribute("unitCode", "PCE");

        BigDecimal lineTax = scale2(line.getTaxAmount());
        BigDecimal lineTotal = scale2(line.getLineTotal());
        BigDecimal lineNet = lineTotal.subtract(lineTax).setScale(2, RoundingMode.HALF_UP);
        if (lineNet.signum() < 0) {
            lineNet = scale2(qty.multiply(scale2(line.getUnitPrice())));
        }
        appendAmountEl(doc, invLine, "cbc:LineExtensionAmount", lineNet, currency);

        Element lineTaxTotal = appendEl(doc, invLine, NS_CAC, "cac:TaxTotal");
        appendAmountEl(doc, lineTaxTotal, "cbc:TaxAmount", lineTax, currency);
        appendAmountEl(doc, lineTaxTotal, "cbc:RoundingAmount", lineNet.add(lineTax), currency);

        TaxType taxType = rate != null ? rate.getTaxType() : TaxType.STANDARD;
        String catCode = mapTaxCategoryCode(taxType);
        BigDecimal percent = rate != null && rate.getRate() != null ? scale2(rate.getRate()) : BigDecimal.ZERO.setScale(2);

        Element item = appendEl(doc, invLine, NS_CAC, "cac:Item");
        appendTextEl(doc, item, NS_CBC, "cbc:Name", nonBlank(line.getDescription(), "Item"));
        Element classifiedTax = appendEl(doc, item, NS_CAC, "cac:ClassifiedTaxCategory");
        appendTextEl(doc, classifiedTax, NS_CBC, "cbc:ID", catCode);
        appendTextEl(doc, classifiedTax, NS_CBC, "cbc:Percent", percent.toPlainString());
        Element scheme = appendEl(doc, classifiedTax, NS_CAC, "cac:TaxScheme");
        appendTextEl(doc, scheme, NS_CBC, "cbc:ID", "VAT");

        Element price = appendEl(doc, invLine, NS_CAC, "cac:Price");
        appendAmountEl(doc, price, "cbc:PriceAmount", scale2(line.getUnitPrice()), currency);
    }

    private Map<String, TaxSubtotalBucket> aggregateTaxBuckets(
            List<InvoiceLine> lines,
            Map<Long, TaxRate> taxRatesById
    ) {
        Map<String, TaxSubtotalBucket> buckets = new LinkedHashMap<>();
        for (InvoiceLine line : lines) {
            TaxRate rate = (line.getTaxRateId() != null && taxRatesById != null)
                    ? taxRatesById.get(line.getTaxRateId())
                    : null;
            TaxType taxType = rate != null ? rate.getTaxType() : TaxType.STANDARD;
            String catCode = mapTaxCategoryCode(taxType);
            BigDecimal percent = rate != null && rate.getRate() != null ? scale2(rate.getRate()) : BigDecimal.ZERO.setScale(2);
            String key = catCode + ":" + percent.toPlainString();

            BigDecimal lineTax = scale2(line.getTaxAmount());
            BigDecimal lineTotal = scale2(line.getLineTotal());
            BigDecimal lineNet = lineTotal.subtract(lineTax).setScale(2, RoundingMode.HALF_UP);
            if (lineNet.signum() < 0) {
                BigDecimal qty = line.getQuantity() != null ? line.getQuantity() : BigDecimal.ONE;
                lineNet = scale2(qty.multiply(scale2(line.getUnitPrice())));
            }

            TaxSubtotalBucket bucket = buckets.computeIfAbsent(key, k -> {
                String exCode = rate != null && rate.getZatcaExemptionCode() != null
                        ? rate.getZatcaExemptionCode()
                        : defaultExemptionCode(catCode);
                String exReason = rate != null && rate.getZatcaExemptionReason() != null
                        ? rate.getZatcaExemptionReason()
                        : defaultExemptionReason(catCode);
                return new TaxSubtotalBucket(catCode, percent, exCode, exReason);
            });
            bucket.taxableAmount = bucket.taxableAmount.add(lineNet);
            bucket.taxAmount = bucket.taxAmount.add(lineTax);
        }
        if (buckets.isEmpty()) {
            buckets.put("S:0.00", new TaxSubtotalBucket("S", BigDecimal.ZERO.setScale(2), null, null));
        }
        return buckets;
    }

    private static String defaultExemptionCode(String catCode) {
        return switch (catCode) {
            case "Z" -> "VATEX-SA-32";
            case "E" -> "VATEX-SA-29";
            case "O" -> "VATEX-SA-OOS";
            default -> null;
        };
    }

    private static String defaultExemptionReason(String catCode) {
        return switch (catCode) {
            case "Z" -> "Zero rated supply";
            case "E" -> "Exempt supply";
            case "O" -> "Not subject to VAT";
            default -> null;
        };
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

    private static void appendAmountEl(Document doc, Element parent, String qName, BigDecimal amount, String currency) {
        Element el = appendTextEl(doc, parent, NS_CBC, qName, scale2(amount).toPlainString());
        el.setAttribute("currencyID", currency);
    }

    private static BigDecimal scale2(BigDecimal val) {
        return (val != null ? val : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    private static String nonBlank(String val, String fallback) {
        return (val != null && !val.isBlank()) ? val.trim() : fallback;
    }

    private static String toXmlString(Document doc) throws Exception {
        Transformer transformer = TransformerFactory.newInstance().newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");
        StringWriter sw = new StringWriter();
        transformer.transform(new DOMSource(doc), new StreamResult(sw));
        return sw.toString();
    }

    private static final class TaxSubtotalBucket {
        final String categoryCode;
        final BigDecimal percent;
        final String exemptionCode;
        final String exemptionReason;
        BigDecimal taxableAmount = BigDecimal.ZERO;
        BigDecimal taxAmount = BigDecimal.ZERO;

        TaxSubtotalBucket(String categoryCode, BigDecimal percent, String exemptionCode, String exemptionReason) {
            this.categoryCode = categoryCode;
            this.percent = percent;
            this.exemptionCode = exemptionCode;
            this.exemptionReason = exemptionReason;
        }
    }
}
