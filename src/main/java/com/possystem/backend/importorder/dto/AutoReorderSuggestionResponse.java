package com.possystem.backend.importorder.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AutoReorderSuggestionResponse {
    String productId;
    String productCode;
    String productName;
    String unit;
    String supplierId;
    String supplierName;
    String supplierEmail;
    int currentStock;
    int pendingIncomingStock;
    int effectiveStock;
    int minStock;
    int targetStock;
    int packSize;
    int suggestedQuantity;
    BigDecimal estimatedUnitCost;
    BigDecimal estimatedTotalCost;
}
