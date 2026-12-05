package com.possystem.backend.importorder.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.List;
@Data
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ImportOrderUpdateRequest {
    String note;

    @NotEmpty(message = "Chi tiết đơn nhập hàng không được để trống")
    @Valid
    List<ImportOrderDetailRequest> importDetails;
}
