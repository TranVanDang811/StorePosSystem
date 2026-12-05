package com.possystem.backend.shift.repository;

import com.possystem.backend.common.enums.ShiftStatus;
import com.possystem.backend.shift.entity.Shift;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ShiftRepository extends JpaRepository<Shift, String>, JpaSpecificationExecutor<Shift> {

    Optional<Shift> findByStatus(ShiftStatus status);
    Optional<Shift> findByStatusAndTerminalId(ShiftStatus status, String terminalId);
    Optional<Shift> findFirstByStatusAndTerminalIdOrderByStartTimeDesc(ShiftStatus status, String terminalId);
    Optional<Shift> findFirstByStatusOrderByStartTimeDesc(ShiftStatus status);
    Optional<Shift> findFirstByStatusAndOpenedBy_IdOrderByStartTimeDesc(ShiftStatus status, String openedById);
    List<Shift> findAllByStatus(ShiftStatus status);
    List<Shift> findAllByStatusAndTerminalId(ShiftStatus status, String terminalId);
    boolean existsByStatus(ShiftStatus status);
    boolean existsByStatusAndTerminalId(ShiftStatus status, String terminalId);
    Optional<Shift> findTopByStatusOrderByEndTimeDesc(ShiftStatus status);
    Optional<Shift> findTopByStatusAndTerminalIdOrderByEndTimeDesc(ShiftStatus status, String terminalId);
    Optional<Shift> findByShiftCode(String shiftCode);

    @Query("SELECT s.terminalId, COUNT(s) FROM Shift s WHERE s.status = :status GROUP BY s.terminalId")
    List<Object[]> countByTerminalIdAndStatus(@Param("status") ShiftStatus status);

    @Query("SELECT s.terminalId, COUNT(s) FROM Shift s WHERE s.status = :status AND s.startTime >= :from AND s.endTime <= :to GROUP BY s.terminalId")
    List<Object[]> countByTerminalIdAndStatusBetween(@Param("status") ShiftStatus status, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
}
