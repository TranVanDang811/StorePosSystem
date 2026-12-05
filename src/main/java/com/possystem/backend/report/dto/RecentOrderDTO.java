package com.possystem.backend.report.dto;

import com.possystem.backend.common.enums.OrderStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RecentOrderDTO {

    String orderId;
    String orderCode;
    BigDecimal amount;
    OrderStatus status;
    LocalDateTime createdAt;
    String itemsSummary;
    Integer totalItems;
    String paymentMethod;
    String cashierName;
    String terminalId;

    public RecentOrderDTO(String orderCode, BigDecimal amount, OrderStatus status, LocalDateTime createdAt) {
        this.orderCode = orderCode;
        this.amount = amount;
        this.status = status;
        this.createdAt = createdAt;
    }
}