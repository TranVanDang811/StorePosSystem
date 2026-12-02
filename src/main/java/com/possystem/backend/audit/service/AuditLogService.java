package com.possystem.backend.audit.service;

import com.possystem.backend.audit.dto.AuditLogQueryRequest;
import com.possystem.backend.audit.dto.AuditLogResponse;
import com.possystem.backend.audit.dto.AuditStatsResponse;
import org.springframework.data.domain.Page;

import java.util.Map;

public interface AuditLogService {
    Page<AuditLogResponse> getAuditLogs(AuditLogQueryRequest request);
    AuditStatsResponse getAuditStats();
    AuditLogResponse getAuditDetail(String id);
    void recordAudit(String eventType, String aggregateType, String aggregateId, String actor, String summary, Map<String, Object> payload);
}
