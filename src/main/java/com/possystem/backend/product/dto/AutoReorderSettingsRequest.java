package com.possystem.backend.product.dto;

import jakarta.validation.constraints.Min;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AutoReorderSettingsRequest {
    Boolean autoReorderEnabled;

    @Min(value = 0, message = "Ngưỡng đặt hàng lại không được âm")
    Integer minStock;

    @Min(value = 0, message = "Tồn kho mục tiêu không được âm")
    Integer targetStock;

    @Min(value = 1, message = "Quy cách đóng gói tối thiểu là 1")
    Integer packSize;
}
