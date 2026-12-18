package com.backend.finledger.sales.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.List;

public record DeliveryNoteRequest(
        @NotNull LocalDate deliveryDate,
        Long warehouseId,
        String driverName,
        String vehicleNo,
        String shippingAddress,
        String notes,
        @NotEmpty @Valid List<DeliveryNoteLineRequest> lines
) {}

