package com.possystem.backend.shift.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.*;
import lombok.experimental.FieldDefaults;


@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CloseShiftRequest {

    @Min(value = 0, message = "Số tờ tiền 500k không được âm")
    @Max(value = 100000, message = "Số tờ tiền không hợp lệ")
    long note500k;
    @Min(value = 0, message = "Số tờ tiền 200k không được âm")
    @Max(value = 100000, message = "Số tờ tiền không hợp lệ")
    long note200k;
    @Min(value = 0, message = "Số tờ tiền 100k không được âm")
    @Max(value = 100000, message = "Số tờ tiền không hợp lệ")
    long note100k;
    @Min(value = 0, message = "Số tờ tiền 50k không được âm")
    @Max(value = 100000, message = "Số tờ tiền không hợp lệ")
    long note50k;
    @Min(value = 0, message = "Số tờ tiền 20k không được âm")
    @Max(value = 100000, message = "Số tờ tiền không hợp lệ")
    long note20k;
    @Min(value = 0, message = "Số tờ tiền 10k không được âm")
    @Max(value = 100000, message = "Số tờ tiền không hợp lệ")
    long note10k;
    @Min(value = 0, message = "Số tờ tiền 5k không được âm")
    @Max(value = 100000, message = "Số tờ tiền không hợp lệ")
    long note5k;
    @Min(value = 0, message = "Số tờ tiền 2k không được âm")
    @Max(value = 100000, message = "Số tờ tiền không hợp lệ")
    long note2k;
    @Min(value = 0, message = "Số tờ tiền 1k không được âm")
    @Max(value = 100000, message = "Số tờ tiền không hợp lệ")
    long note1k;
    @Size(max = 50, message = "Mã quầy POS tối đa 50 ký tự")
    String terminalId;

}