package com.possystem.backend.audit.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AuditLogResponse {
    String id;
    String eventId;
    String eventType;
    String aggregateType;
    String aggregateId;
    String correlationId;
    String actor;
    String summary;
    String payloadJson;
    String severity; // CRITICAL, WARNING, INFO
    LocalDateTime occurredAt;
    LocalDateTime recordedAt;
}
