package com.possystem.backend.shift.service.impl;

import com.possystem.backend.common.enums.ShiftStatus;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.common.observability.PosBusinessMetrics;
import com.possystem.backend.common.outbox.event.PosEventType;
import com.possystem.backend.common.outbox.service.OutboxPublisher;
import com.possystem.backend.common.util.mapper.ShiftMapper;
import com.possystem.backend.shift.dto.*;
import com.possystem.backend.shift.entity.Shift;
import com.possystem.backend.shift.repository.ShiftRepository;
import com.possystem.backend.shift.service.PosTerminalSessionService;
import com.possystem.backend.shift.service.ShiftService;
import com.possystem.backend.shift.util.ShiftReportRenderer;
import com.possystem.backend.payment.repository.PaymentRepository;
import com.possystem.backend.user.entity.User;
import com.possystem.backend.user.service.UserService;
import jakarta.persistence.criteria.JoinType;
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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
public class ShiftServiceImpl implements ShiftService {
    final ShiftMapper shiftMapper;
    final ShiftRepository shiftRepository;
    final PaymentRepository paymentRepository;
    final UserService userService;
    final OutboxPublisher outboxPublisher;
    final PosBusinessMetrics businessMetrics;
    final PosTerminalSessionService posTerminalSessionService;

    @Override
    @Transactional
    public ShiftResponse openShift(OpenShiftRequest request) {
        User currentUser = userService.getCurrentUser();
        String terminalId = (request.getTerminalId() != null && !request.getTerminalId().isBlank())
                ? request.getTerminalId().trim().toUpperCase(Locale.ROOT)
                : "POS_1";

        if (posTerminalSessionService != null) {
            posTerminalSessionService.assertUserCanOperateTerminal(currentUser, terminalId);
        }

        shiftRepository.findFirstByStatusAndTerminalIdOrderByStartTimeDesc(ShiftStatus.OPEN, terminalId)
                .ifPresent(s -> {
                    String ownerInfo = s.getOpenedBy() != null
                            ? " bởi " + s.getOpenedBy().getFullName() + " (" + s.getOpenedBy().getUsername() + ")"
                            : "";
                    throw new AppException(
                            ErrorCode.SHIFT_ALREADY_OPENED,
                            "Ca làm việc tại quầy " + terminalId + " đã được mở" + ownerInfo + " (" + s.getShiftCode()
                                    + ")");
                });

        Shift shift = Shift.builder()
                .shiftCode(generateShiftCode(terminalId))
                .startTime(LocalDateTime.now())
                .terminalId(terminalId)
                .note(request.getNote())
                .openingCash(request.getOpeningCash())
                .status(ShiftStatus.OPEN)
                .openedBy(currentUser)
                .build();

        Shift saved = shiftRepository.save(shift);
        if (posTerminalSessionService != null) {
            posTerminalSessionService.acquireForCurrentUser(terminalId);
        }
        if (businessMetrics != null) {
            businessMetrics.recordShiftOpened(saved.getTerminalId());
        }
        return shiftMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public ShiftResponse closeShift(CloseShiftRequest request) {
        // 1. Lấy user hiện tại
        User currentUser = userService.getCurrentUser();

        // 2. Lấy ca đang mở theo quầy (nếu client không gửi terminalId thì ưu tiên
        // POS_1 rồi fallback ca đang mở duy nhất)
        boolean explicitTerminal = request != null && request.getTerminalId() != null
                && !request.getTerminalId().isBlank();
        String terminalId = explicitTerminal
                ? request.getTerminalId().trim().toUpperCase(Locale.ROOT)
                : "POS_1";

        Shift shift = explicitTerminal
                ? shiftRepository.findFirstByStatusAndTerminalIdOrderByStartTimeDesc(ShiftStatus.OPEN, terminalId)
                        .orElseThrow(() -> new AppException(ErrorCode.NO_OPENED_SHIFT))
                : shiftRepository.findFirstByStatusAndTerminalIdOrderByStartTimeDesc(ShiftStatus.OPEN, terminalId)
                        .or(() -> shiftRepository.findFirstByStatusOrderByStartTimeDesc(ShiftStatus.OPEN))
                        .orElseThrow(() -> new AppException(ErrorCode.NO_OPENED_SHIFT));
        terminalId = shift.getTerminalId() != null ? shift.getTerminalId() : terminalId;

        // Người đang giữ phiên hợp lệ trên quầy, chủ ca hoặc ADMIN/MANAGE đều có thể
        // đóng ca (khi không bị người khác chiếm phiên)
        if (!isPrivilegedUser(currentUser)) {
            if (posTerminalSessionService != null) {
                posTerminalSessionService.assertUserCanOperateTerminal(currentUser, terminalId);
            } else if (shift.getOpenedBy() != null && !shift.getOpenedBy().getId().equals(currentUser.getId())) {
                throw new AppException(
                        ErrorCode.POS_TERMINAL_OCCUPIED,
                        "Quầy " + terminalId + " đang do " + shift.getOpenedBy().getFullName()
                                + " (" + shift.getOpenedBy().getUsername()
                                + ") mở ca.");
            }
        }

        LocalDateTime now = LocalDateTime.now();
        String shiftTerminal = shift.getTerminalId();

        // 3. TIỀN BÁN (CASH) - Phân tách theo quầy thu ngân (Terminal Isolation)
        BigDecimal cashSales = paymentRepository.sumCashByShiftAndTerminal(shift.getStartTime(), now, shiftTerminal);
        if (cashSales == null)
            cashSales = BigDecimal.ZERO;

        // 4. TIỀN REFUND (CASH)
        BigDecimal cashRefunds = paymentRepository.sumCashRefundsByTerminal(shift.getStartTime(), now, shiftTerminal);
        if (cashRefunds == null)
            cashRefunds = BigDecimal.ZERO;

        // 5. EXPECTED CASH
        BigDecimal expectedCash = shift.getOpeningCash().add(cashSales).subtract(cashRefunds);

        // 6. TIỀN THỰC TẾ KIỂM
        BigDecimal countedCash = calculateCash(request);

        // 7. CHÊNH LỆCH
        BigDecimal difference = countedCash.subtract(expectedCash);

        // 8. TIỀN NỘP KÉT
        BigDecimal depositedCash = countedCash.subtract(shift.getOpeningCash());

        // 9. THỐNG KÊ ĐƠN HÀNG & KHÁCH THEO QUẦY
        long totalOrders = paymentRepository.countPaidOrdersByTerminal(shift.getStartTime(), now, shiftTerminal);
        long totalCustomers = paymentRepository.countCustomersByTerminal(shift.getStartTime(), now, shiftTerminal);

        shift.setClosedBy(currentUser);
        shift.setNote500k(request.getNote500k());
        shift.setNote200k(request.getNote200k());
        shift.setNote100k(request.getNote100k());
        shift.setNote50k(request.getNote50k());
        shift.setNote20k(request.getNote20k());
        shift.setNote10k(request.getNote10k());
        shift.setNote5k(request.getNote5k());
        shift.setNote2k(request.getNote2k());
        shift.setNote1k(request.getNote1k());

        shift.setOpeningCash(shift.getOpeningCash());
        shift.setCashSales(cashSales);
        shift.setCashRefunds(cashRefunds);
        shift.setExpectedCash(expectedCash);
        shift.setCountedCash(countedCash);
        shift.setDifference(difference);
        shift.setDepositedCash(depositedCash);
        shift.setTotalOrders(totalOrders);
        shift.setTotalCustomers(totalCustomers);
        shift.setEndTime(now);
        shift.setStatus(ShiftStatus.CLOSED);

        Shift savedShift = shiftRepository.save(shift);
        if (outboxPublisher != null) {
            Map<String, Object> shiftPayload = new LinkedHashMap<>();
            shiftPayload.put("shiftId", savedShift.getId());
            shiftPayload.put("shiftCode", savedShift.getShiftCode());
            shiftPayload.put("terminalId", savedShift.getTerminalId());
            shiftPayload.put("openedByName",
                    savedShift.getOpenedBy() != null ? savedShift.getOpenedBy().getFullName() : null);
            shiftPayload.put("closedByName", currentUser != null ? currentUser.getFullName() : null);
            shiftPayload.put("openingCash", savedShift.getOpeningCash());
            shiftPayload.put("cashSales", savedShift.getCashSales());
            shiftPayload.put("cashRefunds", savedShift.getCashRefunds());
            shiftPayload.put("expectedCash", savedShift.getExpectedCash());
            shiftPayload.put("countedCash", savedShift.getCountedCash());
            shiftPayload.put("difference", savedShift.getDifference());
            shiftPayload.put("totalOrders", savedShift.getTotalOrders());
            shiftPayload.put("totalCustomers", savedShift.getTotalCustomers());
            outboxPublisher.publish(
                    "SHIFT",
                    savedShift.getId() != null ? savedShift.getId() : savedShift.getShiftCode(),
                    PosEventType.SHIFT_CLOSED,
                    "shift:" + (savedShift.getId() != null ? savedShift.getId() : savedShift.getShiftCode()),
                    savedShift.getShiftCode(),
                    shiftPayload);
        }
        if (businessMetrics != null) {
            businessMetrics.recordShiftClosed(savedShift.getTerminalId(), savedShift.getDifference());
        }
        return shiftMapper.toResponse(savedShift);
    }

    @Override
    @Transactional(readOnly = true)
    public ShiftResponse getCurrentShift() {
        return getCurrentShift(null);
    }

    @Override
    @Transactional(readOnly = true)
    public ShiftResponse getCurrentShift(String terminalId) {
        User currentUser = resolveCurrentUserSafely();

        if (terminalId != null && !terminalId.isBlank() && !"ALL".equalsIgnoreCase(terminalId)) {
            String normalizedTerminal = terminalId.trim().toUpperCase(Locale.ROOT);
            if (currentUser != null && posTerminalSessionService != null) {
                posTerminalSessionService.assertUserCanOperateTerminal(currentUser, normalizedTerminal);
            }

            Shift shift = shiftRepository
                    .findFirstByStatusAndTerminalIdOrderByStartTimeDesc(ShiftStatus.OPEN, normalizedTerminal)
                    .orElse(null);

            return shiftMapper.toResponse(shift);
        }

        Shift shift = null;
        if (currentUser != null) {
            shift = shiftRepository
                    .findFirstByStatusAndOpenedBy_IdOrderByStartTimeDesc(ShiftStatus.OPEN, currentUser.getId())
                    .orElse(null);
            if (shift == null && isPrivilegedUser(currentUser)) {
                shift = shiftRepository.findFirstByStatusOrderByStartTimeDesc(ShiftStatus.OPEN).orElse(null);
            }
        } else {
            shift = shiftRepository.findFirstByStatusOrderByStartTimeDesc(ShiftStatus.OPEN).orElse(null);
        }
        return shiftMapper.toResponse(shift);
    }

    private User resolveCurrentUserSafely() {
        try {
            return userService != null ? userService.getCurrentUser() : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private boolean isPrivilegedUser(User user) {
        if (user == null || user.getRoles() == null)
            return false;
        return user.getRoles().stream()
                .map(r -> r.getName() != null ? r.getName().toUpperCase(Locale.ROOT) : "")
                .anyMatch(name -> name.equals("ADMIN") || name.equals("MANAGE"));
    }

    @Override
    public ShiftClosingReportResponse getShiftReport() {
        return getShiftReport(null);
    }

    @Override
    @Transactional(readOnly = true)
    public ShiftClosingReportResponse getShiftReport(String terminalId) {
        Shift shift = null;
        if (terminalId != null && !terminalId.isBlank() && !"ALL".equalsIgnoreCase(terminalId)) {
            shift = shiftRepository
                    .findTopByStatusAndTerminalIdOrderByEndTimeDesc(ShiftStatus.CLOSED, terminalId.trim()).orElse(null);
        }
        if (shift == null) {
            shift = shiftRepository.findTopByStatusOrderByEndTimeDesc(ShiftStatus.CLOSED)
                    .orElseThrow(() -> new AppException(ErrorCode.NO_CLOSED_SHIFT));
        }

        return shiftMapper.toClosingReportResponse(shift);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ShiftClosingReportResponse> getShiftHistory(ShiftHistoryQueryRequest request) {
        int page = Math.max(0, request.getPage());
        int size = Math.min(100, Math.max(1, request.getSize()));
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "endTime", "startTime"));

        Specification<Shift> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            // 1. Quầy POS terminalId
            if (request.getTerminalId() != null && !request.getTerminalId().isBlank()
                    && !"ALL".equalsIgnoreCase(request.getTerminalId())) {
                predicates
                        .add(cb.equal(cb.upper(root.get("terminalId")), request.getTerminalId().trim().toUpperCase()));
            }

            // 2. Trạng thái ca
            if (request.getStatus() != null && !request.getStatus().isBlank()
                    && !"ALL".equalsIgnoreCase(request.getStatus())) {
                try {
                    ShiftStatus status = ShiftStatus.valueOf(request.getStatus().trim().toUpperCase());
                    predicates.add(cb.equal(root.get("status"), status));
                } catch (Exception ignored) {
                }
            } else if (request.getStatus() == null || request.getStatus().isBlank()) {
                predicates.add(cb.equal(root.get("status"), ShiftStatus.CLOSED));
            }

            // 3. Tìm kiếm theo từ khóa
            if (request.getKeyword() != null && !request.getKeyword().isBlank()) {
                String kw = "%" + request.getKeyword().trim().toLowerCase() + "%";
                Predicate codeMatch = cb.like(cb.lower(root.get("shiftCode")), kw);
                Predicate noteMatch = cb.like(cb.lower(root.get("note")), kw);
                Predicate openedMatch = cb.like(cb.lower(root.join("openedBy", JoinType.LEFT).get("fullName")), kw);
                Predicate closedMatch = cb.like(cb.lower(root.join("closedBy", JoinType.LEFT).get("fullName")), kw);
                predicates.add(cb.or(codeMatch, noteMatch, openedMatch, closedMatch));
            }

            // 4. Khoảng thời gian
            if (request.getFromDate() != null && !request.getFromDate().isBlank()) {
                try {
                    LocalDate from = LocalDate.parse(request.getFromDate().trim());
                    predicates
                            .add(cb.greaterThanOrEqualTo(root.get("startTime"), LocalDateTime.of(from, LocalTime.MIN)));
                } catch (Exception ignored) {
                }
            }

            if (request.getToDate() != null && !request.getToDate().isBlank()) {
                try {
                    LocalDate to = LocalDate.parse(request.getToDate().trim());
                    predicates.add(cb.lessThanOrEqualTo(root.get("startTime"), LocalDateTime.of(to, LocalTime.MAX)));
                } catch (Exception ignored) {
                }
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<Shift> shifts = shiftRepository.findAll(spec, pageable);
        return shifts.map(shiftMapper::toClosingReportResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public ShiftHistorySummaryResponse getShiftHistorySummary(String terminalId, String fromDate, String toDate) {
        Specification<Shift> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (terminalId != null && !terminalId.isBlank() && !"ALL".equalsIgnoreCase(terminalId)) {
                predicates.add(cb.equal(cb.upper(root.get("terminalId")), terminalId.trim().toUpperCase()));
            }
            predicates.add(cb.equal(root.get("status"), ShiftStatus.CLOSED));
            if (fromDate != null && !fromDate.isBlank()) {
                try {
                    LocalDate from = LocalDate.parse(fromDate.trim());
                    predicates
                            .add(cb.greaterThanOrEqualTo(root.get("startTime"), LocalDateTime.of(from, LocalTime.MIN)));
                } catch (Exception ignored) {
                }
            }
            if (toDate != null && !toDate.isBlank()) {
                try {
                    LocalDate to = LocalDate.parse(toDate.trim());
                    predicates.add(cb.lessThanOrEqualTo(root.get("startTime"), LocalDateTime.of(to, LocalTime.MAX)));
                } catch (Exception ignored) {
                }
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        List<ShiftClosingReportResponse> content = shiftRepository.findAll(spec).stream()
                .map(shiftMapper::toClosingReportResponse)
                .toList();

        long totalShifts = content.size();
        BigDecimal totalCashSales = BigDecimal.ZERO;
        BigDecimal totalDifference = BigDecimal.ZERO;
        BigDecimal totalOpeningCash = BigDecimal.ZERO;
        BigDecimal totalCountedCash = BigDecimal.ZERO;
        Map<String, Long> terminalBreakdown = new LinkedHashMap<>();

        for (ShiftClosingReportResponse s : content) {
            if (s.getCashSales() != null)
                totalCashSales = totalCashSales.add(s.getCashSales());
            if (s.getDifference() != null)
                totalDifference = totalDifference.add(s.getDifference());
            if (s.getOpeningCash() != null)
                totalOpeningCash = totalOpeningCash.add(s.getOpeningCash());
            if (s.getCountedCash() != null)
                totalCountedCash = totalCountedCash.add(s.getCountedCash());

            String term = s.getTerminalId() != null ? s.getTerminalId() : "POS_1";
            terminalBreakdown.put(term, terminalBreakdown.getOrDefault(term, 0L) + 1);
        }

        return ShiftHistorySummaryResponse.builder()
                .totalShifts(totalShifts)
                .totalCashSales(totalCashSales)
                .totalDifference(totalDifference)
                .totalOpeningCash(totalOpeningCash)
                .totalCountedCash(totalCountedCash)
                .terminalBreakdown(terminalBreakdown)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public ShiftClosingReportResponse getShiftDetail(String shiftIdOrCode) {
        Shift shift = shiftRepository.findByShiftCode(shiftIdOrCode)
                .or(() -> shiftRepository.findById(shiftIdOrCode))
                .orElseThrow(() -> new AppException(ErrorCode.SHIFT_NOT_FOUND));

        return shiftMapper.toClosingReportResponse(shift);
    }

    private BigDecimal calculateCash(CloseShiftRequest r) {
        long total = safe(r.getNote500k()) * 500000L +
                safe(r.getNote200k()) * 200000L +
                safe(r.getNote100k()) * 100000L +
                safe(r.getNote50k()) * 50000L +
                safe(r.getNote20k()) * 20000L +
                safe(r.getNote10k()) * 10000L +
                safe(r.getNote5k()) * 5000L +
                safe(r.getNote2k()) * 2000L +
                safe(r.getNote1k()) * 1000L;

        return BigDecimal.valueOf(total);
    }

    private long safe(Long value) {
        return value == null ? 0 : value;
    }

    private String generateShiftCode(String terminalId) {
        LocalDateTime now = LocalDateTime.now();
        String compactTerminal = "POS1";
        if (terminalId != null && !terminalId.isBlank()) {
            compactTerminal = terminalId.trim().toUpperCase(Locale.ROOT).replace("_", "");
        }
        return String.format("SHIFT-%s-%d%02d%02d-%02d%02d%02d",
                compactTerminal,
                now.getYear(),
                now.getMonthValue(),
                now.getDayOfMonth(),
                now.getHour(),
                now.getMinute(),
                now.getSecond());
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    @Transactional(readOnly = true)
    public ResponseEntity<String> exportShiftReportHtml(String shiftCode) {
        Shift shift = shiftRepository.findByShiftCode(shiftCode)
                .orElseThrow(() -> new AppException(ErrorCode.SHIFT_NOT_FOUND));

        ShiftClosingReportResponse report = shiftMapper.toClosingReportResponse(shift);
        String html = ShiftReportRenderer.render(report);

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .body(html);
    }
}