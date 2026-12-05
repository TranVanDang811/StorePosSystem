package com.possystem.backend.shift.service.impl;

import com.possystem.backend.auth.repository.InvalidatedTokenRepository;
import com.possystem.backend.common.enums.ShiftStatus;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.shift.dto.PosTerminalStatusResponse;
import com.possystem.backend.shift.entity.PosTerminalSession;
import com.possystem.backend.shift.entity.Shift;
import com.possystem.backend.shift.repository.PosTerminalSessionRepository;
import com.possystem.backend.shift.repository.ShiftRepository;
import com.possystem.backend.user.entity.User;
import com.possystem.backend.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PosTerminalSessionServiceImplTest {

    @Mock
    private PosTerminalSessionRepository posTerminalSessionRepository;
    @Mock
    private ShiftRepository shiftRepository;
    @Mock
    private InvalidatedTokenRepository invalidatedTokenRepository;
    @Mock
    private UserService userService;

    @InjectMocks
    private PosTerminalSessionServiceImpl service;

    private User cashier1;
    private User cashier2;

    @BeforeEach
    void setUp() {
        cashier1 = new User();
        cashier1.setId("user-1");
        cashier1.setUsername("cashier01");
        cashier1.setFullName("Thu ngan 1");

        cashier2 = new User();
        cashier2.setId("user-2");
        cashier2.setUsername("cashier02");
        cashier2.setFullName("Thu ngan 2");
    }

    @Test
    @DisplayName("Block second user from logging into POS_1 when Cashier 1 has active session")
    void acquireForLogin_SecondUserSameTerminal_ThrowsOccupied() {
        PosTerminalSession activeSession = PosTerminalSession.builder()
                .terminalId("POS_1")
                .userId("user-1")
                .username("cashier01")
                .fullName("Thu ngan 1")
                .sessionJti("jti-1")
                .active(true)
                .lockedAt(LocalDateTime.now().minusMinutes(2))
                .lastHeartbeatAt(LocalDateTime.now().minusSeconds(30))
                .expiresAt(LocalDateTime.now().plusHours(4))
                .build();

        when(posTerminalSessionRepository.findWithLockByTerminalId("POS_1"))
                .thenReturn(Optional.of(activeSession));
        when(invalidatedTokenRepository.existsById("jti-1")).thenReturn(false);

        AppException ex = assertThrows(AppException.class, () ->
                service.acquireForLogin(cashier2, "POS_1", "jti-2", LocalDateTime.now().plusHours(4)));

        assertEquals(ErrorCode.POS_TERMINAL_OCCUPIED, ex.getErrorCode());
        verify(posTerminalSessionRepository, never()).save(any());
    }

    @Test
    @DisplayName("Allow same user to re-login on POS_1 and allow second user on POS_2")
    void acquireForLogin_SameUserOrDifferentTerminal_Succeeds() {
        PosTerminalSession pos1Session = PosTerminalSession.builder()
                .terminalId("POS_1")
                .userId("user-1")
                .username("cashier01")
                .fullName("Thu ngan 1")
                .sessionJti("jti-1")
                .active(true)
                .lockedAt(LocalDateTime.now().minusMinutes(5))
                .lastHeartbeatAt(LocalDateTime.now().minusMinutes(1))
                .expiresAt(LocalDateTime.now().plusHours(4))
                .build();

        when(posTerminalSessionRepository.findWithLockByTerminalId("POS_1"))
                .thenReturn(Optional.of(pos1Session));
        when(posTerminalSessionRepository.findWithLockByTerminalId("POS_2"))
                .thenReturn(Optional.empty());
        when(invalidatedTokenRepository.existsById("jti-1")).thenReturn(false);

        assertDoesNotThrow(() ->
                service.acquireForLogin(cashier1, "POS_1", "jti-1-new", LocalDateTime.now().plusHours(4)));
        assertDoesNotThrow(() ->
                service.acquireForLogin(cashier2, "POS_2", "jti-2", LocalDateTime.now().plusHours(4)));

        verify(posTerminalSessionRepository, times(2)).save(any(PosTerminalSession.class));
    }

    @Test
    @DisplayName("Allow second user to log into POS_1 and take over OPEN shift once first user logged out")
    void acquireForLogin_OpenShiftAfterLogout_AllowsSecondUserTakeover() {
        PosTerminalSession loggedOutSession = PosTerminalSession.builder()
                .terminalId("POS_1")
                .userId("user-1")
                .username("cashier01")
                .fullName("Thu ngan 1")
                .sessionJti("jti-1")
                .active(false)
                .build();

        when(posTerminalSessionRepository.findWithLockByTerminalId("POS_1"))
                .thenReturn(Optional.of(loggedOutSession));

        assertDoesNotThrow(() ->
                service.acquireForLogin(cashier2, "POS_1", "jti-2", LocalDateTime.now().plusHours(4)));

        assertTrue(loggedOutSession.isActive());
        assertEquals("cashier02", loggedOutSession.getUsername());
        verify(posTerminalSessionRepository).save(loggedOutSession);
    }

    @Test
    @DisplayName("Logout via releaseByTokenJti frees terminal lock for next user")
    void releaseByTokenJti_DeactivatesActiveSessions() {
        PosTerminalSession activeSession = PosTerminalSession.builder()
                .terminalId("POS_1")
                .username("cashier01")
                .sessionJti("jti-1")
                .active(true)
                .build();

        when(posTerminalSessionRepository.findAllBySessionJtiAndActiveTrue("jti-1"))
                .thenReturn(List.of(activeSession));

        service.releaseByTokenJti("jti-1");

        assertFalse(activeSession.isActive());
        verify(posTerminalSessionRepository).save(activeSession);
    }

    @Test
    @DisplayName("forceUnlockTerminal releases stuck login lock cleanly while preserving OPEN shift")
    void forceUnlockTerminal_ReleasesSessionEvenWithOpenShift() {
        PosTerminalSession session = PosTerminalSession.builder()
                .terminalId("POS_2")
                .username("cashier01")
                .active(true)
                .build();
        when(posTerminalSessionRepository.findWithLockByTerminalId("POS_2"))
                .thenReturn(Optional.of(session));

        assertDoesNotThrow(() -> service.forceUnlockTerminal("POS_2"));
        assertFalse(session.isActive());
        verify(posTerminalSessionRepository).save(session);
    }

    @Test
    @DisplayName("getTerminalsStatus returns live occupied state for POS_1 and free for POS_2")
    void getTerminalsStatus_ReturnsKnownTerminals() {
        PosTerminalSession pos1 = PosTerminalSession.builder()
                .terminalId("POS_1")
                .username("cashier01")
                .fullName("Thu ngan 1")
                .sessionJti("jti-1")
                .active(true)
                .lockedAt(LocalDateTime.now().minusMinutes(1))
                .lastHeartbeatAt(LocalDateTime.now())
                .expiresAt(LocalDateTime.now().plusHours(4))
                .build();

        when(userService.getCurrentUser()).thenReturn(cashier2);
        when(shiftRepository.findFirstByStatusAndTerminalIdOrderByStartTimeDesc(eq(ShiftStatus.OPEN), anyString()))
                .thenReturn(Optional.empty());
        when(posTerminalSessionRepository.findByTerminalId("POS_1")).thenReturn(Optional.of(pos1));
        when(posTerminalSessionRepository.findByTerminalId("POS_2")).thenReturn(Optional.empty());
        when(invalidatedTokenRepository.existsById("jti-1")).thenReturn(false);

        List<PosTerminalStatusResponse> statuses = service.getTerminalsStatus();

        assertEquals(2, statuses.size());
        assertEquals("POS_1", statuses.get(0).getTerminalId());
        assertTrue(statuses.get(0).isOccupied());
        assertFalse(statuses.get(0).isOccupiedByCurrentUser());
        assertEquals("POS_2", statuses.get(1).getTerminalId());
        assertFalse(statuses.get(1).isOccupied());
    }

    @Test
    @DisplayName("getTerminalsStatus marks logged-out terminal with OPEN shift as not occupied and ready for takeover")
    void getTerminalsStatus_OpenShiftAfterLogout_ReportsNotOccupied() {
        Shift openShift = new Shift();
        openShift.setTerminalId("POS_2");
        openShift.setShiftCode("SHIFT-POS2-TEST");
        openShift.setStatus(ShiftStatus.OPEN);
        openShift.setOpenedBy(cashier1);

        PosTerminalSession loggedOutSession = PosTerminalSession.builder()
                .terminalId("POS_2")
                .username("cashier01")
                .active(false)
                .build();

        when(userService.getCurrentUser()).thenReturn(cashier2);
        when(shiftRepository.findFirstByStatusAndTerminalIdOrderByStartTimeDesc(ShiftStatus.OPEN, "POS_1"))
                .thenReturn(Optional.empty());
        when(shiftRepository.findFirstByStatusAndTerminalIdOrderByStartTimeDesc(ShiftStatus.OPEN, "POS_2"))
                .thenReturn(Optional.of(openShift));
        when(posTerminalSessionRepository.findByTerminalId("POS_1")).thenReturn(Optional.empty());
        when(posTerminalSessionRepository.findByTerminalId("POS_2")).thenReturn(Optional.of(loggedOutSession));

        List<PosTerminalStatusResponse> statuses = service.getTerminalsStatus();

        PosTerminalStatusResponse pos2 = statuses.get(1);
        assertFalse(pos2.isOccupied());
        assertTrue(pos2.isHasOpenShift());
        assertEquals("SHIFT-POS2-TEST", pos2.getOpenShiftCode());
        assertEquals("cashier01", pos2.getShiftOpenedByUsername());
    }
}
