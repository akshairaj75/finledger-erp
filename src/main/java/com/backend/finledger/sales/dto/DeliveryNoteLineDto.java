package com.backend.finledger.sales.dto;

import java.math.BigDecimal;

public record DeliveryNoteLineDto(
        Long id,
        Short lineNo,
        Long quotationLineId,
        Long itemId,
        String itemSku,
        String itemUnit,
        String description,
        BigDecimal quantity,
        BigDecimal unitCost,
        Long warehouseId
) {}

