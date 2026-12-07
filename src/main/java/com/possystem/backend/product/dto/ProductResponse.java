package com.possystem.backend.product.dto;

import com.possystem.backend.category.dto.CategoryResponse;
import com.possystem.backend.common.enums.ProductStatus;
import com.possystem.backend.common.enums.ProductType;
import com.possystem.backend.supplier.dto.SupplierResponse;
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
public class ProductResponse {
    String id;
    String productCode;
    String name;
    BigDecimal price;
    BigDecimal cost;
    String unit;
    BigDecimal stock;
    Integer minStock;
    Integer targetStock;
    Integer packSize;
    Boolean autoReorderEnabled;
    ProductType productType;
    String recipeUnit;
    BigDecimal conversionFactor;
    BigDecimal fractionalUsed;
    BigDecimal availableRecipeQuantity;
    Integer availableServings;
    BigDecimal recipeCost;
    List<ProductRecipeItemResponse> recipes;
    ProductStatus status;
    CategoryResponse category;
    SupplierResponse supplier;
    String imageUrl;
    LocalDateTime createdAt;
    LocalDateTime updateAt;
}
