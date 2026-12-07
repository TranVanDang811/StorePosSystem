package com.possystem.backend.product.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ProductRecipeItemResponse {
    String id;
    String ingredientId;
    String ingredientCode;
    String ingredientName;
    BigDecimal quantityRequired;
    String unit;
    String ingredientRecipeUnit;
    BigDecimal ingredientAvailableRecipeQuantity;
    BigDecimal estimatedItemCost;
}
