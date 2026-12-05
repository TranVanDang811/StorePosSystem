package com.possystem.backend.shift.repository;

import com.possystem.backend.shift.entity.PosTerminalSession;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PosTerminalSessionRepository extends JpaRepository<PosTerminalSession, String> {

    Optional<PosTerminalSession> findByTerminalId(String terminalId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PosTerminalSession p WHERE p.terminalId = :terminalId")
    Optional<PosTerminalSession> findWithLockByTerminalId(@Param("terminalId") String terminalId);

    List<PosTerminalSession> findAllByUsernameIgnoreCaseAndActiveTrue(String username);

    List<PosTerminalSession> findAllBySessionJtiAndActiveTrue(String sessionJti);
}
