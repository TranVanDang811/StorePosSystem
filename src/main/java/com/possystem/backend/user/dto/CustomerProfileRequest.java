package com.possystem.backend.user.dto;

import jakarta.validation.constraints.Min;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CustomerProfileRequest {
    @Min(value = 0, message = "Điểm tích lũy không được âm")
    int loyaltyPoints;
    String membershipLevel;
}
