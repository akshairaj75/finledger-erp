package com.backend.finledger.company.dto;

public record CompanyDto(
    Long id,
    String code,
    String legalName,
    String legalNameAr,
    String trn,
    String countryCode,
    String baseCurrency,
    Byte fiscalYearStartMonth,
    String address,
    String addressAr,
    String email,
    String phone,
    String logoPath,
    Boolean isActive,
    Boolean allowNegativeStock,
    String crNumber,
    String streetName,
    String buildingNumber,
    String district,
    String city,
    String postalCode
) {
    public CompanyDto(
            Long id, String code, String legalName, String trn,
            String countryCode, String baseCurrency, Byte fiscalYearStartMonth,
            String address, String email, String phone, String logoPath, Boolean isActive) {
        this(id, code, legalName, null, trn, countryCode, baseCurrency, fiscalYearStartMonth,
                address, null, email, phone, logoPath, isActive, false,
                null, null, null, null, null, null);
    }

    public CompanyDto(
            Long id, String code, String legalName, String trn,
            String countryCode, String baseCurrency, Byte fiscalYearStartMonth,
            String address, String email, String phone, String logoPath, Boolean isActive,
            Boolean allowNegativeStock) {
        this(id, code, legalName, null, trn, countryCode, baseCurrency, fiscalYearStartMonth,
                address, null, email, phone, logoPath, isActive, allowNegativeStock,
                null, null, null, null, null, null);
    }

    public CompanyDto(
            Long id, String code, String legalName, String trn,
            String countryCode, String baseCurrency, Byte fiscalYearStartMonth,
            String address, String email, String phone, String logoPath, Boolean isActive,
            Boolean allowNegativeStock, String crNumber, String streetName,
            String buildingNumber, String district, String city, String postalCode) {
        this(id, code, legalName, null, trn, countryCode, baseCurrency, fiscalYearStartMonth,
                address, null, email, phone, logoPath, isActive, allowNegativeStock,
                crNumber, streetName, buildingNumber, district, city, postalCode);
    }
}

