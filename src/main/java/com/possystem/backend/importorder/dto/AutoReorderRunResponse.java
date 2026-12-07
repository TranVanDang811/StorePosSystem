package com.possystem.backend.importorder.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AutoReorderRunResponse {
    int checkedProductsCount;
    int triggeredProductsCount;
    int createdOrdersCount;
    int updatedOrdersCount;
    List<ImportOrderResponse> orders;
    List<AutoReorderSuggestionResponse> suggestions;
}
