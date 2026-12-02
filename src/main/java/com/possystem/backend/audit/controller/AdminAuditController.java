package com.possystem.backend.audit.controller;

import com.possystem.backend.audit.dto.AuditLogQueryRequest;
import com.possystem.backend.audit.dto.AuditLogResponse;
import com.possystem.backend.audit.dto.AuditStatsResponse;
import com.possystem.backend.audit.service.AuditLogService;
import com.possystem.backend.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/audit-logs")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Tag(name = "Admin System Audit Logs", description = "Trung tâm giám sát nhật ký hoạt động hệ thống (Chỉ dành riêng cho ADMIN)")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAuditController {

    AuditLogService auditLogService;

    @GetMapping
    @Operation(summary = "Truy vấn danh sách nhật ký hoạt động có phân trang và bộ lọc nâng cao")
    public ResponseEntity<ApiResponse<Page<AuditLogResponse>>> getAuditLogs(
            @ModelAttribute AuditLogQueryRequest request) {
        Page<AuditLogResponse> page = auditLogService.getAuditLogs(request);
        return ResponseEntity.ok(ApiResponse.<Page<AuditLogResponse>>builder()
                .code(200)
                .result(page)
                .build());
    }

    @GetMapping("/stats")
    @Operation(summary = "Lấy thống kê nhanh hoạt động hệ thống trong ngày (KPIs, thao tác nhạy cảm, top nhân sự)")
    public ResponseEntity<ApiResponse<AuditStatsResponse>> getAuditStats() {
        AuditStatsResponse stats = auditLogService.getAuditStats();
        return ResponseEntity.ok(ApiResponse.<AuditStatsResponse>builder()
                .code(200)
                .result(stats)
                .build());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Xem chi tiết một bản ghi nhật ký hoạt động kèm payload JSON đầy đủ")
    public ResponseEntity<ApiResponse<AuditLogResponse>> getAuditDetail(@PathVariable String id) {
        AuditLogResponse detail = auditLogService.getAuditDetail(id);
        return ResponseEntity.ok(ApiResponse.<AuditLogResponse>builder()
                .code(200)
                .result(detail)
                .build());
    }
}
