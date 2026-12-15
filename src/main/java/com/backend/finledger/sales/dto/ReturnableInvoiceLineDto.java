package com.backend.finledger.sales.dto;

import java.math.BigDecimal;

public record ReturnableInvoiceLineDto(
        Long originalInvoiceLineId,
        Short lineNo,
        Long itemId,
        String description,
        BigDecimal originalQty,
        BigDecimal creditedQty,
        BigDecimal remainingQty,
        BigDecimal unitPrice,
        BigDecimal discountPct,
        Long taxRateId,
        Long accountId,
        Long warehouseId,
        BigDecimal unitCost,
        Long costCenterId
) {}
