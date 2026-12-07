package com.possystem.backend.product.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ProductRecipeUpdateRequest {

    @NotNull(message = "Danh sách nguyên liệu công thức không được null")
    @Valid
    List<ProductRecipeItemRequest> items;
}
