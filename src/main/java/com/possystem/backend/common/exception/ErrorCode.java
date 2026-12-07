package com.possystem.backend.common.exception;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.time.LocalDateTime;

@Getter
@AllArgsConstructor
public enum ErrorCode {
    // ===== System errors =====
    UNCATEGORIZED_EXCEPTION(1000, "Uncategorized error", HttpStatus.INTERNAL_SERVER_ERROR),
    INTERNAL_SERVER_ERROR(1001, "Internal server error", HttpStatus.INTERNAL_SERVER_ERROR),
    SERVER_ERROR(1002, "Error deleting photos on Cloudinary", HttpStatus.INTERNAL_SERVER_ERROR),
    // ===== Auth errors =====
    UNAUTHENTICATED(2001, "Xác thực không thành công. Vui lòng đăng nhập lại", HttpStatus.UNAUTHORIZED),
    UNAUTHORIZED(2002, "You do not have permission", HttpStatus.FORBIDDEN),
    TOKEN_EXPIRED(2003, "Token expired", HttpStatus.UNAUTHORIZED),
    INVALID_TOKEN(2004, "Invalid token", HttpStatus.BAD_REQUEST),
    TOKEN_GENERATION_FAILED(2005, "Token generation failed", HttpStatus.BAD_REQUEST),
    // ===== Validation errors =====
    INVALID_KEY(3000, "Invalid validation key", HttpStatus.BAD_REQUEST),
    FIRSTNAME_INVALID(3001, "FirstName must be at least {min} characters", HttpStatus.BAD_REQUEST),
    USERNAME_INVALID(3002, "Username must be at least {min} characters", HttpStatus.BAD_REQUEST),
    PASSWORD_INVALID(3003, "Password must be at least {min} characters", HttpStatus.BAD_REQUEST),
    INVALID_DOB(3004, "Your age must be at least {min}", HttpStatus.BAD_REQUEST),
    INVALID_QUANTITY(3005, "Quantity must be between {min} and {max}", HttpStatus.BAD_REQUEST),
    PASSWORD_REQUIRED(3006, "Password required", HttpStatus.BAD_REQUEST),
    INVALID_PASSWORD(3007,"Incorrect old password provided", HttpStatus.BAD_REQUEST),
    UPLOAD_FAILED(3008, "Image upload failed", HttpStatus.BAD_REQUEST),
    INVALID_JSON(3009, "Invalid JSON format", HttpStatus.BAD_REQUEST),
    COUPON_INVALID(3010,"The coupon code has expired or is not yet valid.",HttpStatus.BAD_REQUEST),
    INVALID_DISCOUNT_CODE(3011,"Discount invalid",HttpStatus.BAD_REQUEST),
    INVALID_ORDER_AMOUNT(3012,"Invalid order amount",HttpStatus.BAD_REQUEST),
    PAYMENT_NOT_REFUNDABLE(3013,"This payment cannot be refunded.",HttpStatus.BAD_REQUEST),
    INVALID_REFUND_AMOUNT(3014, "Invalid refund amount.",HttpStatus.BAD_REQUEST),
    JSON_PARSE_ERROR(3015,"Invalid or unreadable JSON format in request body.",HttpStatus.BAD_REQUEST),
    INVALID_PAYMENT_AMOUNT(3016,"The customer did not give enough money.",HttpStatus.BAD_REQUEST),
    PRODUCT_NOT_BELONG_TO_SUPPLIER(3017,"Not owned by this supplier",HttpStatus.BAD_REQUEST),
    ERROR_CREATING_ORDER_PDF(3018,"Error when creating a PDF form",HttpStatus.BAD_REQUEST),
    INVALID_REQUEST(3019, "Invalid request parameters", HttpStatus.BAD_REQUEST),
    // ===== Resource not found =====
    USER_NOT_FOUND(4001, "User not found", HttpStatus.NOT_FOUND),
    PRODUCT_NOT_FOUND(4002, "Product not found", HttpStatus.NOT_FOUND),
    ORDER_NOT_FOUND(4003, "Order not found", HttpStatus.NOT_FOUND),
    CART_NOT_FOUND(4004, "Cart not found", HttpStatus.NOT_FOUND),
    CATEGORY_NOT_FOUND(4005, "Category not found", HttpStatus.NOT_FOUND),
    SUPPLIER_NOT_FOUND(4006, "Supplier not found", HttpStatus.NOT_FOUND),
    ROLE_NOT_FOUND(4007, "Role not found", HttpStatus.NOT_FOUND),
    INVALID_STATUS(4008, "INVALID STATUS", HttpStatus.NOT_FOUND),
    IMPORT_ORDER_NOT_FOUND(4009, "Import Order not found", HttpStatus.NOT_FOUND),
    DISCOUNT_NOT_FOUND_MESSAGE(4010, "Discount not found with id:", HttpStatus.NOT_FOUND),
    DISCOUNT_NOT_ACTIVE(4011,"Discount not active",HttpStatus.NOT_FOUND),
    DISCOUNT_NOT_FOUND(4012,"Discount not found",HttpStatus.NOT_FOUND),
    NOT_ENOUGH_POINTS(4013,"Not enough points to use",HttpStatus.NOT_FOUND),
    PAYMENT_NOT_FOUND(4014,"Payment not found",HttpStatus.NOT_FOUND),
    IMPORT_ORDER_DETAIL_NOT_FOUND(4015, "Import Order Detail not found", HttpStatus.NOT_FOUND),
    NO_CLOSED_SHIFT(4016,"No closed shift",HttpStatus.NOT_FOUND),
    SHIFT_NOT_FOUND(4017,"Shift not found",HttpStatus.NOT_FOUND),
    CONVERSATION_NOT_FOUND(4018, "Conversation not found", HttpStatus.NOT_FOUND),


    // ===== Business rules =====
    ORDER_ALREADY_SHIPPED(5001, "Cannot delete a shipped order", HttpStatus.BAD_REQUEST),
    CANNOT_CANCEL_ORDER(5002, "Cannot cancel this order in its current state", HttpStatus.CONFLICT),
    SUPPLIER_NAME_ALREADY_EXISTS(5003, "Supplier name already exists", HttpStatus.BAD_REQUEST),
    DUPLICATE_RESOURCE(5004,"Repeat data.",HttpStatus.CONFLICT),
    COUPON_NOT_EXISTS(5005,"Coupon code does not exist:",HttpStatus.CONFLICT),
    PAYMENT_ALREADY_EXISTS(5006, "Payment already exists", HttpStatus.BAD_REQUEST),
    USERNAME_ALREADY_EXISTS(5007, "Username already exists", HttpStatus.BAD_REQUEST),
    ORDER_NOT_EXISTED(5008, "Order not existed", HttpStatus.CONFLICT),
    NAME_SUPPLIER_NOT_EXISTS(5009, "Name supplier not exists", HttpStatus.CONFLICT),
    PRODUCT_DISCONTINUED(5010,"The word DISCONTINUED cannot be changed.",HttpStatus.BAD_REQUEST),
    PRODUCT_OUT_OF_STOCK(5011,"Do not enable ACTIVE if stock = 0",HttpStatus.BAD_REQUEST),
    ORDER_ALREADY_PAID(5012,"Order already paid",HttpStatus.BAD_REQUEST),
    PRODUCT_CODE_EXISTED(5013,"Product code already exists",HttpStatus.BAD_REQUEST),
    SHIFT_ALREADY_OPENED(5014,"Shift already opened",HttpStatus.BAD_REQUEST),
    NO_OPENED_SHIFT(5015,"No shift opened",HttpStatus.BAD_REQUEST),
    CATEGORY_HAS_PRODUCTS(5016, "Cannot delete category containing products", HttpStatus.BAD_REQUEST),
    CATEGORY_NAME_ALREADY_EXISTS(5017, "Category name already exists", HttpStatus.BAD_REQUEST),
    SUPPLIER_HAS_DEPENDENCIES(5018, "Cannot delete supplier containing products or import orders", HttpStatus.BAD_REQUEST),
    POS_TERMINAL_OCCUPIED(5019, "Quầy POS này đang có tài khoản khác đăng nhập hoặc mở ca", HttpStatus.CONFLICT),
    PHONE_ALREADY_EXISTS(5020, "Số điện thoại đã được sử dụng cho tài khoản khác", HttpStatus.CONFLICT),
    SELF_LOYALTY_DAILY_LIMIT_EXCEEDED(5021, "Tài khoản nhân viên đã đạt giới hạn tự tích/đổi điểm hôm nay (tối đa 2 đơn/ngày). Nếu là khách vãng lai, vui lòng xóa SĐT trước khi thanh toán.", HttpStatus.BAD_REQUEST),
    LOYALTY_DAILY_LIMIT_EXCEEDED(5022, "Số điện thoại này đã đạt giới hạn tích điểm trong ngày (tối đa 4 đơn/ngày) để chống gian lận. Nếu là khách vãng lai, vui lòng xóa SĐT hoặc liên hệ Quản lý.", HttpStatus.BAD_REQUEST),
    LOYALTY_ADJUSTMENT_INVALID(5023, "Số điểm điều chỉnh không hợp lệ hoặc vượt quá số dư hiện tại", HttpStatus.BAD_REQUEST),
    TOO_MANY_REQUESTS(6001, "Too many requests. Please try again later.", HttpStatus.TOO_MANY_REQUESTS),
    ;
    private final int code;
    private final String message;
    private final HttpStatus statusCode;
}
