package com.possystem.backend.shift.service;

import com.possystem.backend.shift.dto.PosTerminalStatusResponse;
import com.possystem.backend.user.entity.User;

import java.time.LocalDateTime;
import java.util.List;

public interface PosTerminalSessionService {

    String normalizeTerminalId(String terminalId);

    void acquireForLogin(User user, String terminalId, String sessionJti, LocalDateTime expiresAt);

    PosTerminalStatusResponse acquireForCurrentUser(String terminalId);

    void heartbeat(String terminalId);

    void releaseForCurrentUser(String terminalId);

    void releaseByTokenJti(String sessionJti);

    default void refreshActiveSessionsForUser(String username, String newJti, LocalDateTime expiresAt) {
        // Default no-op for mocked unit tests
    }

    default void releaseAllForUser(String username) {
        // Default no-op for mocked unit tests
    }

    void forceUnlockTerminal(String terminalId);

    void assertUserCanOperateTerminal(User user, String terminalId);

    default void assertUsernameCanOperateTerminal(String username, String terminalId) {
        if (username == null || username.isBlank()) {
            return;
        }
        User u = new User();
        u.setUsername(username);
        assertUserCanOperateTerminal(u, terminalId);
    }

    List<PosTerminalStatusResponse> getTerminalsStatus();
}
