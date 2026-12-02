package com.possystem.backend.shift.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ShiftHistoryQueryRequest {
    String terminalId; // "ALL", "POS_1", "POS_2", or null
    String fromDate;   // YYYY-MM-DD
    String toDate;     // YYYY-MM-DD
    String keyword;    // shiftCode, staff name
    String status;     // "CLOSED", "OPEN", "ALL"

    @Builder.Default
    int page = 0;

    @Builder.Default
    int size = 15;
}
