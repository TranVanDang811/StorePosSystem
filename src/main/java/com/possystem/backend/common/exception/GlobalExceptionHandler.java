package com.possystem.backend.common.exception;

import com.possystem.backend.common.response.ApiResponse;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

import java.util.Map;

@ControllerAdvice
@Slf4j
public class GlobalExceptionHandler {
    // Xử lý lỗi custom AppException
    @ExceptionHandler(AppException.class)
    public ResponseEntity<ApiResponse<?>> handleAppException(AppException ex) {
        ErrorCode errorCode = ex.getErrorCode();
        return ResponseEntity
                .status(errorCode.getStatusCode())
                .body(ApiResponse.error(errorCode.getCode(), ex.getMessage()));
    }

    // Lỗi validate @Valid (BindException)
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiResponse<?>> handleBindException(BindException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .findFirst()
                .orElse("Validation error");
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error(HttpStatus.BAD_REQUEST.value(), message));
    }

    // Lỗi kiểu dữ liệu không hợp lệ
    @ExceptionHandler(TypeMismatchException.class)
    public ResponseEntity<ApiResponse<?>> handleTypeMismatch(TypeMismatchException ex) {
        String message = "Invalid value for parameter: " + ex.getPropertyName();
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error(HttpStatus.BAD_REQUEST.value(), message));
    }

    // Lỗi khi JSON không đọc được
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<?>> handleHttpMessageNotReadable(HttpMessageNotReadableException ex) {
        log.warn("Invalid HTTP message payload: {}", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error(HttpStatus.BAD_REQUEST.value(), "Invalid JSON format or unreadable request payload"));
    }

    // Thiếu request param
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<?>> handleMissingParams(MissingServletRequestParameterException ex) {
        String message = "Missing parameter: " + ex.getParameterName();
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error(HttpStatus.BAD_REQUEST.value(), message));
    }

    // Lỗi vi phạm constraint (VD: @Min, @Max)
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<?>> handleConstraintViolation(ConstraintViolationException ex) {
        String message = ex.getConstraintViolations().stream()
                .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                .findFirst()
                .orElse("Validation error");
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error(HttpStatus.BAD_REQUEST.value(), message));
    }

    // Sai method (GET thay vì POST)
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<?>> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        String message = "Method not supported: " + ex.getMethod();
        return ResponseEntity
                .status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(ApiResponse.error(HttpStatus.METHOD_NOT_ALLOWED.value(), message));
    }

    // Sai Content-Type (VD: cần JSON mà gửi form-data)
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<?>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex) {
        return ResponseEntity
                .status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(ApiResponse.error(HttpStatus.UNSUPPORTED_MEDIA_TYPE.value(), "Unsupported media type"));
    }


    // xử lý tất cả exception không rõ loại
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Object>> handleUncategorized(Exception ex) {
        ErrorCode errorCode = ErrorCode.UNCATEGORIZED_EXCEPTION;
        log.error("Uncategorized exception: ", ex);

        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error(errorCode.getCode(), errorCode.getMessage()));
    }
    // 403 Forbidden - không đủ quyền truy cập
    // Xử lý lỗi truy cập không hợp lệ (ví dụ: không đủ quyền)
    @ExceptionHandler(value = org.springframework.security.access.AccessDeniedException.class)
    ResponseEntity<ApiResponse<Object>> handlingAccessDeniedException(AccessDeniedException exception) {
        ErrorCode errorCode = ErrorCode.UNAUTHORIZED; // Lỗi truy cập trái phép

        return ResponseEntity.status(errorCode.getStatusCode()) // Trả về mã lỗi và thông báo tương ứng
                .body(ApiResponse.builder()
                        .code(errorCode.getCode())
                        .message(errorCode.getMessage())
                        .build());
    }

    // xử lý lỗi validate @Valid
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Object>> handleValidation(MethodArgumentNotValidException ex) {
        String defaultMessage = ex.getFieldError() != null ? ex.getFieldError().getDefaultMessage() : "Validation error";
        ErrorCode errorCode = ErrorCode.INVALID_KEY;

        Map<String, Object> attributes = null;
        boolean isEnumKey = false;
        try {
            if (defaultMessage != null) {
                errorCode = ErrorCode.valueOf(defaultMessage);
                isEnumKey = true;
            }

            if (!ex.getBindingResult().getAllErrors().isEmpty()) {
                var violation = ex.getBindingResult().getAllErrors().get(0)
                        .unwrap(jakarta.validation.ConstraintViolation.class);

                attributes = violation.getConstraintDescriptor().getAttributes();
                log.debug("Validation attributes: {}", attributes);
            }
        } catch (IllegalArgumentException e) {
            log.debug("Validation message is literal string: {}", defaultMessage);
        } catch (Exception e) {
            log.error("Failed to extract constraint violation attributes", e);
        }

        String message;
        if (isEnumKey) {
            message = (attributes != null)
                    ? mapAttribute(errorCode.getMessage(), attributes)
                    : errorCode.getMessage();
        } else {
            message = defaultMessage;
        }

        return ResponseEntity.badRequest()
                .body(ApiResponse.error(errorCode.getCode(), message));
    }

    @ExceptionHandler({ObjectOptimisticLockingFailureException.class, jakarta.persistence.OptimisticLockException.class})
    public ResponseEntity<ApiResponse<?>> handleOptimisticLockingFailure(Exception ex) {
        log.warn("Optimistic locking conflict: {}", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(ApiResponse.error(HttpStatus.CONFLICT.value(), "Dữ liệu đã được cập nhật bởi một phiên làm việc khác. Vui lòng tải lại và thử lại."));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<?>> handleIllegalArgumentException(IllegalArgumentException ex) {
        log.warn("Illegal argument: {}", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error(HttpStatus.BAD_REQUEST.value(), "Tham số yêu cầu không hợp lệ"));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ApiResponse<?>> handleIllegalStateException(IllegalStateException ex) {
        log.warn("Illegal state: {}", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error(HttpStatus.BAD_REQUEST.value(), "Trạng thái xử lý không hợp lệ"));
    }

    private String mapAttribute(String message, Map<String, Object> attributes) {
        if (attributes.containsKey("min")) {
            message = message.replace("{min}", String.valueOf(attributes.get("min")));
        }
        if (attributes.containsKey("max")) {
            message = message.replace("{max}", String.valueOf(attributes.get("max")));
        }
        return message;
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<?>> handleDataIntegrityViolationException(DataIntegrityViolationException ex) {
        log.error("Data integrity violation: {}", ex.getMessage());

        String message = ex.getMessage();
        if (message != null && (message.contains("foreign key") || message.contains("Cannot delete or update a parent row") || message.contains("fk_"))) {
            return ResponseEntity
                    .status(HttpStatus.BAD_REQUEST)
                    .body(ApiResponse.error(HttpStatus.BAD_REQUEST.value(), "Không thể xóa hoặc cập nhật dữ liệu do có liên kết ràng buộc với dữ liệu khác trong hệ thống"));
        }

        ErrorCode errorCode = ErrorCode.DUPLICATE_RESOURCE;
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(ApiResponse.error(errorCode.getCode(), errorCode.getMessage()));
    }

}
