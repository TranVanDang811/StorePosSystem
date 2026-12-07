package com.possystem.backend.product.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ProductRecipeItemRequest {

    @NotBlank(message = "Vui lòng chọn nguyên liệu")
    String ingredientId;

    @NotNull(message = "Vui lòng nhập định lượng nguyên liệu")
    @DecimalMin(value = "0.001", message = "Định lượng phải lớn hơn 0")
    BigDecimal quantityRequired;

    String unit;
}
