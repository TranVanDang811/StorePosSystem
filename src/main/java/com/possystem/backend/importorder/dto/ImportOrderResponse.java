package com.possystem.backend.importorder.dto;

import com.possystem.backend.common.enums.ConfirmStatus;
import com.possystem.backend.common.enums.ImportStatus;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ImportOrderResponse {
    String id;
    String note;
    ImportStatus status;
    ConfirmStatus confirmStatus;
    LocalDateTime importDate;
    LocalDateTime importUpdateDate;
    int totalQuantity;
    BigDecimal totalPrice;
    String supplierId;
    String supplierName;
    int totalReceivedQuantity;
    int totalConfirmedQuantity;
    BigDecimal actualTotalPrice;
    boolean overdue;
    long daysSinceOrder;
    List<ImportOrderDetailResponse> importDetails;
}
