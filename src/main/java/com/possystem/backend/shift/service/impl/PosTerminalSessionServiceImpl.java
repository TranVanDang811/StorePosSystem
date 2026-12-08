package com.possystem.backend.shift.service.impl;

import com.possystem.backend.auth.repository.InvalidatedTokenRepository;
import com.possystem.backend.auth.service.JwtValidationCacheService;
import com.possystem.backend.common.enums.ShiftStatus;
import org.springframework.beans.factory.annotation.Autowired;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.shift.dto.PosTerminalStatusResponse;
import com.possystem.backend.shift.entity.PosTerminalSession;
import com.possystem.backend.shift.entity.Shift;
import com.possystem.backend.shift.repository.PosTerminalSessionRepository;
import com.possystem.backend.shift.repository.ShiftRepository;
import com.possystem.backend.shift.service.PosTerminalSessionService;
import com.possystem.backend.user.entity.User;
import com.possystem.backend.user.service.UserService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class PosTerminalSessionServiceImpl implements PosTerminalSessionService {

    static final String DEFAULT_TERMINAL = "POS_1";
    static final List<String> KNOWN_TERMINALS = List.of("POS_1", "POS_2");
    static final long HEARTBEAT_TIMEOUT_MINUTES = 15;

    PosTerminalSessionRepository posTerminalSessionRepository;
    ShiftRepository shiftRepository;
    InvalidatedTokenRepository invalidatedTokenRepository;
    UserService userService;
    @lombok.experimental.NonFinal
    @Autowired(required = false)
    JwtValidationCacheService jwtValidationCacheService;

    @Override
    public String normalizeTerminalId(String terminalId) {
        if (terminalId == null || terminalId.isBlank()) {
            return DEFAULT_TERMINAL;
        }
        return terminalId.trim().toUpperCase(Locale.ROOT);
    }

    @Override
    @Transactional
    public void acquireForLogin(User user, String terminalId, String sessionJti, LocalDateTime expiresAt) {
        String normalized = normalizeTerminalId(terminalId);
        LocalDateTime now = LocalDateTime.now();

        PosTerminalSession session = posTerminalSessionRepository.findWithLockByTerminalId(normalized)
                .orElseGet(() -> PosTerminalSession.builder().terminalId(normalized).build());

        if (isSessionOccupiedByAnotherUser(session, user.getUsername(), now)) {
            throw new AppException(
                    ErrorCode.POS_TERMINAL_OCCUPIED,
                    buildOccupiedMessage(normalized, session.getFullName(), session.getUsername(), false)
            );
        }

        boolean sameOwnerActive = session.isActive()
                && session.getUsername() != null
                && session.getUsername().equalsIgnoreCase(user.getUsername());

        session.setUserId(user.getId());
        session.setUsername(user.getUsername());
        session.setFullName(user.getFullName());
        session.setSessionJti(sessionJti);
        session.setActive(true);
        if (!sameOwnerActive || session.getLockedAt() == null) {
            session.setLockedAt(now);
        }
        session.setLastHeartbeatAt(now);
        session.setExpiresAt(expiresAt != null ? expiresAt : now.plusHours(12));

        posTerminalSessionRepository.save(session);
        log.info("POS terminal {} locked by user {}", normalized, user.getUsername());
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    @Transactional
    public PosTerminalStatusResponse acquireForCurrentUser(String terminalId) {
        User currentUser = userService.getCurrentUser();
        String normalized = normalizeTerminalId(terminalId);

        JwtMeta jwtMeta = extractCurrentJwtMeta();
        acquireForLogin(currentUser, normalized, jwtMeta.jti(), jwtMeta.expiresAt());

        return buildTerminalStatus(normalized, currentUser);
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    @Transactional
    public void heartbeat(String terminalId) {
        User currentUser = userService.getCurrentUser();
        String normalized = normalizeTerminalId(terminalId);
        LocalDateTime now = LocalDateTime.now();

        PosTerminalSession session = posTerminalSessionRepository.findWithLockByTerminalId(normalized)
                .orElse(null);

        if (session != null && isSessionOccupiedByAnotherUser(session, currentUser.getUsername(), now)) {
            throw new AppException(
                    ErrorCode.POS_TERMINAL_OCCUPIED,
                    buildOccupiedMessage(normalized, session.getFullName(), session.getUsername(), false)
            );
        }

        if (session == null) {
            session = PosTerminalSession.builder().terminalId(normalized).build();
        }

        JwtMeta jwtMeta = extractCurrentJwtMeta();
        session.setUserId(currentUser.getId());
        session.setUsername(currentUser.getUsername());
        session.setFullName(currentUser.getFullName());
        if (jwtMeta.jti() != null) {
            session.setSessionJti(jwtMeta.jti());
        }
        if (jwtMeta.expiresAt() != null) {
            session.setExpiresAt(jwtMeta.expiresAt());
        } else if (session.getExpiresAt() == null) {
            session.setExpiresAt(now.plusHours(12));
        }
        if (!session.isActive() || session.getLockedAt() == null) {
            session.setLockedAt(now);
        }
        session.setActive(true);
        session.setLastHeartbeatAt(now);
        posTerminalSessionRepository.save(session);
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    @Transactional
    public void releaseForCurrentUser(String terminalId) {
        User currentUser = userService.getCurrentUser();
        if (terminalId != null && !terminalId.isBlank()) {
            String normalized = normalizeTerminalId(terminalId);
            posTerminalSessionRepository.findWithLockByTerminalId(normalized).ifPresent(session -> {
                if (session.isActive()
                        && session.getUsername() != null
                        && session.getUsername().equalsIgnoreCase(currentUser.getUsername())) {
                    session.setActive(false);
                    posTerminalSessionRepository.save(session);
                    log.info("Released POS terminal {} lock for user {}", normalized, currentUser.getUsername());
                }
            });
            return;
        }

        List<PosTerminalSession> userSessions = posTerminalSessionRepository
                .findAllByUsernameIgnoreCaseAndActiveTrue(currentUser.getUsername());
        for (PosTerminalSession session : userSessions) {
            session.setActive(false);
            posTerminalSessionRepository.save(session);
        }
    }

    @Override
    @Transactional
    public void releaseByTokenJti(String sessionJti) {
        if (sessionJti == null || sessionJti.isBlank()) {
            return;
        }
        List<PosTerminalSession> sessions = posTerminalSessionRepository.findAllBySessionJtiAndActiveTrue(sessionJti);
        for (PosTerminalSession session : sessions) {
            session.setActive(false);
            posTerminalSessionRepository.save(session);
            log.info("Released POS terminal {} on token logout", session.getTerminalId());
        }
    }

    @Override
    @Transactional
    public void refreshActiveSessionsForUser(String username, String newJti, LocalDateTime expiresAt) {
        if (username == null || username.isBlank()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        List<PosTerminalSession> userSessions = posTerminalSessionRepository
                .findAllByUsernameIgnoreCaseAndActiveTrue(username.trim());
        for (PosTerminalSession session : userSessions) {
            if (newJti != null) {
                session.setSessionJti(newJti);
            }
            if (expiresAt != null) {
                session.setExpiresAt(expiresAt);
            }
            session.setLastHeartbeatAt(now);
            posTerminalSessionRepository.save(session);
        }
    }

    @Override
    @Transactional
    public void releaseAllForUser(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        List<PosTerminalSession> userSessions = posTerminalSessionRepository
                .findAllByUsernameIgnoreCaseAndActiveTrue(username.trim());
        for (PosTerminalSession session : userSessions) {
            session.setActive(false);
            posTerminalSessionRepository.save(session);
            log.info("Released POS terminal {} for deactivated/deleted user {}", session.getTerminalId(), username);
        }
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional
    public void forceUnlockTerminal(String terminalId) {
        String normalized = normalizeTerminalId(terminalId);
        posTerminalSessionRepository.findWithLockByTerminalId(normalized).ifPresent(session -> {
            session.setActive(false);
            posTerminalSessionRepository.save(session);
            log.warn("Force-unlocked POS terminal {} by admin/manager (open shift if any stays preserved)", normalized);
        });
    }

    @Override
    @Transactional(readOnly = true)
    public void assertUserCanOperateTerminal(User user, String terminalId) {
        if (user == null) {
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        }
        assertUsernameCanOperateTerminal(user.getUsername(), terminalId);
    }

    @Override
    @Transactional(readOnly = true)
    public void assertUsernameCanOperateTerminal(String username, String terminalId) {
        if (username == null || username.isBlank()) {
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        }
        String normalized = normalizeTerminalId(terminalId);

        PosTerminalSession session = posTerminalSessionRepository.findByTerminalId(normalized).orElse(null);
        if (session != null && isSessionOccupiedByAnotherUser(session, username, LocalDateTime.now())) {
            throw new AppException(
                    ErrorCode.POS_TERMINAL_OCCUPIED,
                    buildOccupiedMessage(normalized, session.getFullName(), session.getUsername(), false)
            );
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<PosTerminalStatusResponse> getTerminalsStatus() {
        User currentUser = userService.getCurrentUser();
        return KNOWN_TERMINALS.stream()
                .map(term -> buildTerminalStatus(term, currentUser))
                .toList();
    }

    private PosTerminalStatusResponse buildTerminalStatus(String terminalId, User currentUser) {
        LocalDateTime now = LocalDateTime.now();
        Shift openShift = shiftRepository
                .findFirstByStatusAndTerminalIdOrderByStartTimeDesc(ShiftStatus.OPEN, terminalId)
                .orElse(null);

        PosTerminalSession session = posTerminalSessionRepository.findByTerminalId(terminalId).orElse(null);
        boolean sessionAlive = session != null && isSessionAlive(session, now);
        boolean isMine = sessionAlive
                && currentUser != null
                && session.getUsername() != null
                && session.getUsername().equalsIgnoreCase(currentUser.getUsername());

        String shiftOpenerUsername = (openShift != null && openShift.getOpenedBy() != null)
                ? openShift.getOpenedBy().getUsername()
                : null;
        String shiftOpenerFullName = (openShift != null && openShift.getOpenedBy() != null)
                ? openShift.getOpenedBy().getFullName()
                : null;

        return PosTerminalStatusResponse.builder()
                .terminalId(terminalId)
                .occupied(sessionAlive)
                .occupiedByCurrentUser(isMine)
                .occupiedByUsername(sessionAlive ? session.getUsername() : null)
                .occupiedByFullName(sessionAlive ? session.getFullName() : null)
                .hasOpenShift(openShift != null)
                .openShiftCode(openShift != null ? openShift.getShiftCode() : null)
                .shiftOpenedByUsername(shiftOpenerUsername)
                .shiftOpenedByFullName(shiftOpenerFullName)
                .lockedAt(sessionAlive ? session.getLockedAt() : (openShift != null ? openShift.getStartTime() : null))
                .build();
    }

    private boolean isSessionOccupiedByAnotherUser(PosTerminalSession session, String currentUsername, LocalDateTime now) {
        if (!isSessionAlive(session, now)) {
            return false;
        }
        return session.getUsername() != null && !session.getUsername().equalsIgnoreCase(currentUsername);
    }

    private boolean isSessionAlive(PosTerminalSession session, LocalDateTime now) {
        if (session == null || !session.isActive()) {
            return false;
        }
        if (session.getExpiresAt() != null && session.getExpiresAt().isBefore(now)) {
            return false;
        }
        if (session.getLastHeartbeatAt() != null
                && session.getLastHeartbeatAt().isBefore(now.minusMinutes(HEARTBEAT_TIMEOUT_MINUTES))) {
            return false;
        }
        if (session.getSessionJti() != null && invalidatedTokenRepository != null) {
            boolean revoked = jwtValidationCacheService != null
                    ? jwtValidationCacheService.isTokenRevoked(session.getSessionJti(), invalidatedTokenRepository)
                    : invalidatedTokenRepository.existsById(session.getSessionJti());
            if (revoked) {
                return false;
            }
        }
        return true;
    }

    private boolean isSameUser(User a, User b) {
        if (a == null || b == null) return false;
        if (a.getId() != null && b.getId() != null && a.getId().equals(b.getId())) {
            return true;
        }
        return a.getUsername() != null && b.getUsername() != null
                && a.getUsername().equalsIgnoreCase(b.getUsername());
    }

    private String buildOccupiedMessage(String terminalId, String fullName, String username, boolean hasOpenShift) {
        String actor = (fullName != null && !fullName.isBlank())
                ? fullName + " (" + username + ")"
                : username;
        if (hasOpenShift) {
            return "Quầy " + terminalId + " đang có ca làm việc mở bởi tài khoản " + actor
                    + ". Hai tài khoản không thể cùng sử dụng một quầy POS!";
        }
        return "Quầy " + terminalId + " đang được đăng nhập bởi tài khoản " + actor
                + ". Hai tài khoản không thể cùng đăng nhập một quầy POS!";
    }

    private JwtMeta extractCurrentJwtMeta() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt) {
            LocalDateTime exp = jwt.getExpiresAt() != null
                    ? LocalDateTime.ofInstant(jwt.getExpiresAt(), ZoneId.systemDefault())
                    : null;
            return new JwtMeta(jwt.getId(), exp);
        }
        return new JwtMeta(null, null);
    }

    private record JwtMeta(String jti, LocalDateTime expiresAt) {}
}
