package com.backend.finledger.security.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterCompanyRequest(
        @NotBlank(message = "Company code is required")
        @Size(max = 20, message = "Company code cannot exceed 20 characters")
        String companyCode,

        @NotBlank(message = "Company legal name is required")
        @Size(max = 200, message = "Legal name cannot exceed 200 characters")
        String legalName,

        @Size(max = 20, message = "TRN cannot exceed 20 characters")
        String trn,

        @Size(max = 2, message = "Country code must be 2 characters")
        String countryCode,

        @Size(max = 3, message = "Base currency must be 3 characters")
        String baseCurrency,

        @Min(value = 1, message = "Fiscal year start month must be between 1 and 12")
        @Max(value = 12, message = "Fiscal year start month must be between 1 and 12")
        Byte fiscalYearStartMonth,

        @NotBlank(message = "Admin full name is required")
        @Size(max = 150, message = "Full name cannot exceed 150 characters")
        String adminFullName,

        @NotBlank(message = "Admin email is required")
        @Email(message = "Valid email is required")
        @Size(max = 150, message = "Email cannot exceed 150 characters")
        String adminEmail,

        @NotBlank(message = "Password is required")
        @Size(min = 8, max = 100, message = "Password must be between 8 and 100 characters")
        String password
) {}
