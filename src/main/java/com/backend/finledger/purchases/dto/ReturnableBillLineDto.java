package com.backend.finledger.purchases.dto;

import java.math.BigDecimal;

public record ReturnableBillLineDto(
        Long originalBillLineId,
        Short lineNo,
        Long itemId,
        Long accountId,
        Long warehouseId,
        String description,
        BigDecimal originalQty,
        BigDecimal returnedQty,
        BigDecimal remainingQty,
        BigDecimal unitPrice,
        Long taxRateId,
        Long costCenterId
) {}
