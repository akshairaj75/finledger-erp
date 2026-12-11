package com.backend.finledger.zatca.client;

import java.util.List;

/**
 * Structured result returned after submitting an invoice/note to ZATCA compliance, clearance, or reporting APIs.
 */
public record ZatcaSubmissionResult(
        String validationStatus,
        String clearanceStatus,
        String reportingStatus,
        String clearedInvoiceBase64,
        List<String> warningMessages,
        List<String> errorMessages,
        String rawResponse
) {
    public boolean isSuccess() {
        return "PASS".equalsIgnoreCase(validationStatus) || "WARNING".equalsIgnoreCase(validationStatus);
    }
}
