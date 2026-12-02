package com.possystem.backend.shift.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ShiftHistorySummaryResponse {
    long totalShifts;
    BigDecimal totalCashSales;
    BigDecimal totalDifference;
    BigDecimal totalOpeningCash;
    BigDecimal totalCountedCash;
    Map<String, Long> terminalBreakdown;
}
