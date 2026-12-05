package com.possystem.backend.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AuthenticationRequest {
    @NotBlank(message = "Tên đăng nhập không được để trống")
    String username;

    @NotBlank(message = "Mật khẩu không được để trống")
    String password;

    // Quầy POS đang đăng nhập (VD: POS_1, POS_2) - tùy chọn
    String terminalId;

    // Đánh dấu đăng nhập thẳng vào POS (Admin/Manage cũng kiểm tra khóa quầy khi true)
    Boolean posLogin;
}
