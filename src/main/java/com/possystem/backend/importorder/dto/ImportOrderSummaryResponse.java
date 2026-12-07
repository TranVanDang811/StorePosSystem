package com.possystem.backend.importorder.dto;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ImportOrderSummaryResponse {
    // Pending scope KPIs
    long totalPending;
    long draftCount;
    long autoDraftCount;
    long receivingCount;
    long partiallyImportedCount;
    long overdueCount;

    // Confirmed scope KPIs
    long totalConfirmed;
    long importedCount;
    long cancelledCount;
    long totalConfirmedItems;
    BigDecimal totalConfirmedAmount;
}
