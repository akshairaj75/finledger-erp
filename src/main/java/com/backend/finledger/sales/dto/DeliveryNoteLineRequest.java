package com.backend.finledger.sales.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record DeliveryNoteLineRequest(
        Short lineNo,
        Long quotationLineId,
        Long itemId,
        @NotBlank String description,
        @NotNull @DecimalMin("0.0001") BigDecimal quantity,
        Long warehouseId
) {}

