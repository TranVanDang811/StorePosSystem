package com.possystem.backend.common.outbox.repository;

import com.possystem.backend.common.outbox.entity.AuditEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface AuditEventRepository extends JpaRepository<AuditEvent, String>, JpaSpecificationExecutor<AuditEvent> {
    boolean existsByEventId(String eventId);
    Optional<AuditEvent> findByEventId(String eventId);
    Page<AuditEvent> findAllByOrderByOccurredAtDesc(Pageable pageable);
    Page<AuditEvent> findByAggregateIdOrderByOccurredAtDesc(String aggregateId, Pageable pageable);

    @Query("SELECT COUNT(a) FROM AuditEvent a WHERE a.occurredAt >= :start AND a.occurredAt <= :end")
    long countEventsBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Query("SELECT COUNT(a) FROM AuditEvent a WHERE a.occurredAt >= :start AND a.occurredAt <= :end AND a.eventType IN :types")
    long countSensitiveEventsBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end, @Param("types") List<String> types);

    @Query("SELECT COUNT(DISTINCT a.actor) FROM AuditEvent a WHERE a.occurredAt >= :start AND a.occurredAt <= :end")
    long countDistinctActorsBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Query("SELECT a.actor, COUNT(a) as total FROM AuditEvent a WHERE a.occurredAt >= :start AND a.occurredAt <= :end GROUP BY a.actor ORDER BY total DESC")
    List<Object[]> findTopActorsBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end, Pageable pageable);

    @Query("SELECT a.aggregateType, COUNT(a) FROM AuditEvent a WHERE a.occurredAt >= :start AND a.occurredAt <= :end GROUP BY a.aggregateType")
    List<Object[]> countByAggregateTypeBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);
}
