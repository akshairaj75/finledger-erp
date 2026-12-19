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
        Long warehouseId,
        BigDecimal quotedQuantity
) {
    public DeliveryNoteLineDto(
            Long id,
            Short lineNo,
            Long quotationLineId,
            Long itemId,
            String itemSku,
            String itemUnit,
            String description,
            BigDecimal quantity,
            BigDecimal unitCost,
            Long warehouseId) {
        this(id, lineNo, quotationLineId, itemId, itemSku, itemUnit, description, quantity, unitCost, warehouseId, null);
    }
}

