package com.possystem.backend.audit.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.possystem.backend.audit.dto.AuditLogQueryRequest;
import com.possystem.backend.audit.dto.AuditLogResponse;
import com.possystem.backend.audit.dto.AuditStatsResponse;
import com.possystem.backend.audit.service.AuditLogService;
import com.possystem.backend.common.outbox.entity.AuditEvent;
import com.possystem.backend.common.outbox.repository.AuditEventRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class AuditLogServiceImpl implements AuditLogService {

    private static final List<String> CRITICAL_EVENTS = List.of(
            "OrderCancelled", "PaymentFailed", "AuthLoginFailed", "UserDeleted", "UserLocked", "LoyaltyFraudSuspected"
    );

    private static final List<String> WARNING_EVENTS = List.of(
            "ReceiptReprinted", "PriceChanged", "ShiftClosed", "VoucherRedeemed",
            "UserRoleUpdated", "InventoryUpdated", "SelfLoyaltyPurchase", "LoyaltyPointsAdjusted"
    );

    AuditEventRepository auditEventRepository;
    ObjectMapper objectMapper;

    @Override
    @Transactional(readOnly = true)
    public Page<AuditLogResponse> getAuditLogs(AuditLogQueryRequest request) {
        int page = Math.max(0, request.getPage());
        int size = Math.min(100, Math.max(1, request.getSize()));
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "occurredAt"));

        Specification<AuditEvent> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            // 1. Keyword search (summary, aggregateId, actor)
            if (request.getKeyword() != null && !request.getKeyword().isBlank()) {
                String kw = "%" + request.getKeyword().trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("summary")), kw),
                        cb.like(cb.lower(root.get("aggregateId")), kw),
                        cb.like(cb.lower(root.get("actor")), kw)
                ));
            }

            // 2. Module (aggregateType: ORDER, PAYMENT, INVENTORY, VOUCHER, SHIFT, etc.)
            if (request.getModule() != null && !request.getModule().isBlank() && !"ALL".equalsIgnoreCase(request.getModule())) {
                predicates.add(cb.equal(cb.upper(root.get("aggregateType")), request.getModule().trim().toUpperCase()));
            }

            // 3. Event Type
            if (request.getEventType() != null && !request.getEventType().isBlank() && !"ALL".equalsIgnoreCase(request.getEventType())) {
                predicates.add(cb.equal(root.get("eventType"), request.getEventType().trim()));
            }

            // 4. Actor
            if (request.getActor() != null && !request.getActor().isBlank()) {
                predicates.add(cb.like(cb.lower(root.get("actor")), "%" + request.getActor().trim().toLowerCase() + "%"));
            }

            // 5. Date range
            if (request.getFromDate() != null && !request.getFromDate().isBlank()) {
                try {
                    LocalDate from = LocalDate.parse(request.getFromDate().trim());
                    predicates.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), LocalDateTime.of(from, LocalTime.MIN)));
                } catch (Exception ignored) {
                }
            }

            if (request.getToDate() != null && !request.getToDate().isBlank()) {
                try {
                    LocalDate to = LocalDate.parse(request.getToDate().trim());
                    predicates.add(cb.lessThanOrEqualTo(root.get("occurredAt"), LocalDateTime.of(to, LocalTime.MAX)));
                } catch (Exception ignored) {
                }
            }

            // 6. Severity
            if (request.getSeverity() != null && !request.getSeverity().isBlank() && !"ALL".equalsIgnoreCase(request.getSeverity())) {
                String sev = request.getSeverity().trim().toUpperCase();
                if ("CRITICAL".equals(sev)) {
                    predicates.add(root.get("eventType").in(CRITICAL_EVENTS));
                } else if ("WARNING".equals(sev)) {
                    predicates.add(root.get("eventType").in(WARNING_EVENTS));
                } else if ("INFO".equals(sev)) {
                    predicates.add(cb.and(
                            cb.not(root.get("eventType").in(CRITICAL_EVENTS)),
                            cb.not(root.get("eventType").in(WARNING_EVENTS))
                    ));
                }
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<AuditEvent> entities = auditEventRepository.findAll(spec, pageable);
        return entities.map(this::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public AuditStatsResponse getAuditStats() {
        LocalDateTime startOfDay = LocalDateTime.of(LocalDate.now(), LocalTime.MIN);
        LocalDateTime endOfDay = LocalDateTime.of(LocalDate.now(), LocalTime.MAX);

        long totalToday = auditEventRepository.countEventsBetween(startOfDay, endOfDay);
        long sensitiveToday = auditEventRepository.countSensitiveEventsBetween(startOfDay, endOfDay, CRITICAL_EVENTS);
        long distinctActorsToday = auditEventRepository.countDistinctActorsBetween(startOfDay, endOfDay);

        // Top 5 actors
        List<Object[]> rawTop = auditEventRepository.findTopActorsBetween(startOfDay, endOfDay, PageRequest.of(0, 5));
        List<AuditStatsResponse.ActorStat> topActors = new ArrayList<>();
        if (rawTop != null) {
            for (Object[] row : rawTop) {
                String actor = row[0] != null ? String.valueOf(row[0]) : "N/A";
                long count = row[1] != null ? ((Number) row[1]).longValue() : 0L;
                topActors.add(new AuditStatsResponse.ActorStat(actor, count));
            }
        }

        // Module breakdown
        List<Object[]> rawModules = auditEventRepository.countByAggregateTypeBetween(startOfDay, endOfDay);
        Map<String, Long> moduleBreakdown = new LinkedHashMap<>();
        if (rawModules != null) {
            for (Object[] row : rawModules) {
                String mod = row[0] != null ? String.valueOf(row[0]) : "OTHER";
                long count = row[1] != null ? ((Number) row[1]).longValue() : 0L;
                moduleBreakdown.put(mod, count);
            }
        }

        return AuditStatsResponse.builder()
                .totalToday(totalToday)
                .sensitiveToday(sensitiveToday)
                .distinctActorsToday(distinctActorsToday)
                .topActors(topActors)
                .moduleBreakdown(moduleBreakdown)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public AuditLogResponse getAuditDetail(String id) {
        AuditEvent entity = auditEventRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy bản ghi nhật ký với ID: " + id));
        return toResponse(entity);
    }

    @Override
    @Transactional
    public void recordAudit(String eventType, String aggregateType, String aggregateId, String actor, String summary, Map<String, Object> payload) {
        String eventId = UUID.randomUUID().toString();
        String payloadJson = "{}";
        try {
            if (payload != null) {
                payloadJson = objectMapper.writeValueAsString(payload);
            }
        } catch (Exception e) {
            payloadJson = String.valueOf(payload);
        }

        LocalDateTime now = LocalDateTime.now();
        AuditEvent audit = AuditEvent.builder()
                .eventId(eventId)
                .eventType(eventType)
                .aggregateType(aggregateType)
                .aggregateId(aggregateId)
                .actor(actor != null && !actor.isBlank() ? actor : "SYSTEM")
                .summary(summary != null ? summary : eventType + " " + aggregateId)
                .payloadJson(payloadJson)
                .occurredAt(now)
                .recordedAt(now)
                .build();

        auditEventRepository.save(audit);
    }

    private AuditLogResponse toResponse(AuditEvent entity) {
        String severity = "INFO";
        if (CRITICAL_EVENTS.contains(entity.getEventType())) {
            severity = "CRITICAL";
        } else if (WARNING_EVENTS.contains(entity.getEventType())) {
            severity = "WARNING";
        }

        return AuditLogResponse.builder()
                .id(entity.getId())
                .eventId(entity.getEventId())
                .eventType(entity.getEventType())
                .aggregateType(entity.getAggregateType())
                .aggregateId(entity.getAggregateId())
                .correlationId(entity.getCorrelationId())
                .actor(entity.getActor())
                .summary(entity.getSummary())
                .payloadJson(entity.getPayloadJson())
                .severity(severity)
                .occurredAt(entity.getOccurredAt())
                .recordedAt(entity.getRecordedAt())
                .build();
    }
}
