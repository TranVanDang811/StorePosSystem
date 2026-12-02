package com.possystem.backend.audit.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AuditLogQueryRequest {
    String keyword;
    String module;      // aggregateType: ORDER, PAYMENT, INVENTORY, VOUCHER, SHIFT, USER, etc.
    String eventType;   // OrderCancelled, ShiftClosed, etc.
    String actor;       // Cashier or admin username
    String fromDate;    // YYYY-MM-DD
    String toDate;      // YYYY-MM-DD
    String severity;    // ALL, CRITICAL, WARNING, INFO

    @Builder.Default
    int page = 0;

    @Builder.Default
    int size = 20;
}
