package com.backend.finledger.sales.entity;

/**
 * ZATCA Phase 2 invoice transaction category:
 * STANDARD (0100000 - B2B Clearance) vs SIMPLIFIED (0200000 - B2C Reporting).
 */
public enum ZatcaInvoiceType {
    STANDARD,
    SIMPLIFIED
}
