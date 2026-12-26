package com.backend.finledger.zatca.validation;

import com.backend.finledger.common.BusinessException;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.sales.entity.Customer;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceLine;
import com.backend.finledger.sales.entity.ZatcaInvoiceType;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Shared ZATCA Phase 2 pre-validation enforced before CSR generation,
 * invoice posting (when ZATCA is onboarded), and XML submission.
 */
public final class ZatcaValidator {

    private static final Pattern KSA_TRN_PATTERN = Pattern.compile("^3\\d{13}3$");
    private static final int MAX_TLV_TAG_BYTES = 255;

    private ZatcaValidator() {}

    public static void validateSeller(Company company) {
        if (company == null) {
            throw new BusinessException("ZATCA_SELLER_REQUIRED",
                    "Seller company profile is required for ZATCA Phase 2.");
        }
        requireNonBlank(company.getLegalName(), "ZATCA_SELLER_NAME_REQUIRED",
                "Seller legal name is required for ZATCA Phase 2.");
        int nameBytes = company.getLegalName().trim().getBytes(StandardCharsets.UTF_8).length;
        if (nameBytes > MAX_TLV_TAG_BYTES) {
            throw new BusinessException("ZATCA_SELLER_NAME_TOO_LONG",
                    "Seller legal name exceeds ZATCA QR TLV limit of 255 UTF-8 bytes (got " + nameBytes + ").");
        }
        validateTrn(company.getTrn(), "ZATCA_SELLER_TRN_INVALID",
                "Seller VAT TRN must be a 15-digit Saudi number starting and ending with 3.");
        requireNonBlank(company.getCrNumber(), "ZATCA_SELLER_CRN_REQUIRED",
                "Seller CRN (Commercial Registration Number) is required for ZATCA Phase 2.");
        requireNonBlank(company.getStreetName(), "ZATCA_SELLER_ADDRESS_REQUIRED",
                "Seller street name (Saudi National Address) is required for ZATCA Phase 2.");
        requireNonBlank(company.getBuildingNumber(), "ZATCA_SELLER_ADDRESS_REQUIRED",
                "Seller building number (Saudi National Address) is required for ZATCA Phase 2.");
        requireNonBlank(company.getDistrict(), "ZATCA_SELLER_ADDRESS_REQUIRED",
                "Seller district (Saudi National Address) is required for ZATCA Phase 2.");
        requireNonBlank(company.getCity(), "ZATCA_SELLER_ADDRESS_REQUIRED",
                "Seller city (Saudi National Address) is required for ZATCA Phase 2.");
        requireNonBlank(company.getPostalCode(), "ZATCA_SELLER_ADDRESS_REQUIRED",
                "Seller postal code (Saudi National Address) is required for ZATCA Phase 2.");
    }

    public static void validateBuyer(Customer customer, boolean isStandardB2B) {
        if (customer == null) {
            throw new BusinessException("ZATCA_BUYER_REQUIRED",
                    "Customer details are required for ZATCA Phase 2.");
        }
        requireNonBlank(customer.getName(), "ZATCA_BUYER_NAME_REQUIRED",
                "Buyer name is required for ZATCA Phase 2.");
        if (isStandardB2B) {
            validateTrn(customer.getTrn(), "ZATCA_BUYER_TRN_INVALID",
                    "Standard (B2B) tax invoice requires a 15-digit buyer VAT TRN starting and ending with 3.");
            requireNonBlank(customer.getStreetName(), "ZATCA_BUYER_ADDRESS_REQUIRED",
                    "Standard (B2B) tax invoice requires buyer street name.");
            requireNonBlank(customer.getBuildingNumber(), "ZATCA_BUYER_ADDRESS_REQUIRED",
                    "Standard (B2B) tax invoice requires buyer building number.");
            requireNonBlank(customer.getDistrict(), "ZATCA_BUYER_ADDRESS_REQUIRED",
                    "Standard (B2B) tax invoice requires buyer district.");
            requireNonBlank(customer.getCity(), "ZATCA_BUYER_ADDRESS_REQUIRED",
                    "Standard (B2B) tax invoice requires buyer city.");
            requireNonBlank(customer.getPostalCode(), "ZATCA_BUYER_ADDRESS_REQUIRED",
                    "Standard (B2B) tax invoice requires buyer postal code.");
        }
    }

    public static void validateLineDescriptions(Invoice invoice) {
        if (invoice == null || invoice.getLines() == null || invoice.getLines().isEmpty()) {
            return;
        }
        int idx = 1;
        for (InvoiceLine line : invoice.getLines()) {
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

    public static void validateInvoiceForZatca(Invoice invoice, Company company, Customer customer) {
        validateSeller(company);
        boolean isStandardB2B = resolveIsStandardB2B(invoice, customer);
        validateBuyer(customer, isStandardB2B);
        validateLineDescriptions(invoice);
    }

    private static boolean resolveIsStandardB2B(Invoice invoice, Customer customer) {
        if (invoice != null && invoice.getZatcaInvoiceType() != null) {
            return invoice.getZatcaInvoiceType() == ZatcaInvoiceType.STANDARD;
        }
        return customer != null && customer.getTrn() != null && !customer.getTrn().isBlank();
    }

    private static void validateTrn(String trn, String code, String message) {
        if (trn == null || !KSA_TRN_PATTERN.matcher(trn.trim()).matches()) {
            throw new BusinessException(code, message);
        }
    }

    private static void requireNonBlank(String value, String code, String message) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(code, message);
        }
    }
}
