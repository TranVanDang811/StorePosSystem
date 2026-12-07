package com.possystem.backend.user.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LoyaltyTransactionResponse {
    String id;
    String transactionType;
    int pointsChange;
    int balanceAfter;
    String referenceId;
    String note;
    LocalDateTime createdAt;
}
