package com.backend.finledger.sales.dto;

import java.math.BigDecimal;

public record CustomerDto(
        Long id,
        Long companyId,
        String code,
        String name,
        String trn,
        String email,
        String phone,
        String billingAddress,
        String countryCode,
        String currencyCode,
        Short paymentTermsDays,
        BigDecimal creditLimit,
        Long arAccountId,
        Long accountManagerId,
        Long sourceLeadId,
        Boolean isActive,
        String streetName,
        String buildingNumber,
        String district,
        String city,
        String postalCode
) {
    public CustomerDto(
            Long id, Long companyId, String code, String name, String trn,
            String email, String phone, String billingAddress, String countryCode,
            String currencyCode, Short paymentTermsDays, BigDecimal creditLimit,
            Long arAccountId, Long accountManagerId, Long sourceLeadId, Boolean isActive) {
        this(id, companyId, code, name, trn, email, phone, billingAddress, countryCode,
                currencyCode, paymentTermsDays, creditLimit, arAccountId, accountManagerId,
                sourceLeadId, isActive, null, null, null, null, null);
    }
}

