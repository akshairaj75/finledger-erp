package com.backend.finledger.company.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CompanyUpdateRequest(
    @NotBlank(message = "Legal name is required")
    String legalName,

    String legalNameAr,

    String trn,

    @NotBlank(message = "Country code is required")
    String countryCode,

    @NotBlank(message = "Base currency is required")
    String baseCurrency,

    @NotNull(message = "Fiscal year start month is required")
    Byte fiscalYearStartMonth,

    String address,
    String addressAr,
    String email,
    String phone,
    Boolean isActive,
    Boolean allowNegativeStock,
    Boolean removeLogo,
    String crNumber,
    String streetName,
    String buildingNumber,
    String district,
    String city,
    String postalCode
) {
    public CompanyUpdateRequest(
            String legalName, String trn, String countryCode, String baseCurrency,
            Byte fiscalYearStartMonth, String address, String email, String phone,
            Boolean isActive) {
        this(legalName, null, trn, countryCode, baseCurrency, fiscalYearStartMonth,
                address, null, email, phone, isActive, false, false,
                null, null, null, null, null, null);
    }

    public CompanyUpdateRequest(
            String legalName, String trn, String countryCode, String baseCurrency,
            Byte fiscalYearStartMonth, String address, String email, String phone,
            Boolean isActive, Boolean allowNegativeStock) {
        this(legalName, null, trn, countryCode, baseCurrency, fiscalYearStartMonth,
                address, null, email, phone, isActive, allowNegativeStock, false,
                null, null, null, null, null, null);
    }

    public CompanyUpdateRequest(
            String legalName, String trn, String countryCode, String baseCurrency,
            Byte fiscalYearStartMonth, String address, String email, String phone,
            Boolean isActive, Boolean allowNegativeStock, Boolean removeLogo) {
        this(legalName, null, trn, countryCode, baseCurrency, fiscalYearStartMonth,
                address, null, email, phone, isActive, allowNegativeStock, removeLogo,
                null, null, null, null, null, null);
    }

    public CompanyUpdateRequest(
            String legalName, String trn, String countryCode, String baseCurrency,
            Byte fiscalYearStartMonth, String address, String email, String phone,
            Boolean isActive, Boolean allowNegativeStock, Boolean removeLogo,
            String crNumber, String streetName, String buildingNumber,
            String district, String city, String postalCode) {
        this(legalName, null, trn, countryCode, baseCurrency, fiscalYearStartMonth,
                address, null, email, phone, isActive, allowNegativeStock, removeLogo,
                crNumber, streetName, buildingNumber, district, city, postalCode);
    }
}
