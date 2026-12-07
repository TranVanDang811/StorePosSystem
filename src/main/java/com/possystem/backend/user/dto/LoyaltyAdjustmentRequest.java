package com.possystem.backend.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LoyaltyAdjustmentRequest {

    @NotNull(message = "Vui lòng nhập số điểm điều chỉnh")
    Integer pointsChange;

    @NotBlank(message = "Vui lòng nhập lý do điều chỉnh hoặc thu hồi điểm")
    @Size(max = 200, message = "Lý do tối đa 200 ký tự")
    String reason;
}
