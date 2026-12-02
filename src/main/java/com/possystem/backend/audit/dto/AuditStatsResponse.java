package com.possystem.backend.audit.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AuditStatsResponse {
    long totalToday;
    long sensitiveToday;
    long distinctActorsToday;
    List<ActorStat> topActors;
    Map<String, Long> moduleBreakdown;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class ActorStat {
        String actor;
        long count;
    }
}
