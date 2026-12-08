package com.possystem.backend.product.dto;

import com.possystem.backend.common.enums.ProductStatus;
import com.possystem.backend.common.enums.ProductType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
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
public class ProductRequest {
    String productCode;

    @NotBlank(message = "Tên sản phẩm không được để trống")
    String name;

    @NotNull(message = "Giá bán không được để trống")
    @DecimalMin(value = "0.0", message = "Giá bán không được nhỏ hơn 0")
    BigDecimal price;

    @NotNull(message = "Giá vốn không được để trống")
    @DecimalMin(value = "0.0", message = "Giá vốn không được nhỏ hơn 0")
    BigDecimal cost;

    String unit;

    @DecimalMin(value = "0.0", message = "Tồn kho không được nhỏ hơn 0")
    BigDecimal stock;

    @Min(value = 0, message = "Ngưỡng đặt hàng lại không được âm")
    Integer minStock;

    @Min(value = 0, message = "Tồn kho mục tiêu không được âm")
    Integer targetStock;

    @Min(value = 1, message = "Quy cách đóng gói tối thiểu là 1")
    Integer packSize;

    Boolean autoReorderEnabled;

    ProductType productType;
    String recipeUnit;

    @DecimalMin(value = "0.001", message = "Hệ số quy đổi phải lớn hơn 0")
    BigDecimal conversionFactor;

    ProductStatus status;
    String categoryName;
    String supplierName;

    @jakarta.validation.constraints.Pattern(
            regexp = "^$|^https?://[\\S]+$",
            message = "URL ảnh phải bắt đầu bằng http:// hoặc https://"
    )
    String imageUrl;
}
