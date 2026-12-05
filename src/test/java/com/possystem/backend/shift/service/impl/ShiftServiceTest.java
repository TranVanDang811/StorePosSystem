package com.possystem.backend.shift.service.impl;

import com.possystem.backend.common.enums.ShiftStatus;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.common.util.mapper.ShiftMapper;
import com.possystem.backend.payment.repository.PaymentRepository;
import com.possystem.backend.shift.dto.CloseShiftRequest;
import com.possystem.backend.shift.dto.OpenShiftRequest;
import com.possystem.backend.shift.dto.ShiftResponse;
import com.possystem.backend.shift.entity.Shift;
import com.possystem.backend.shift.repository.ShiftRepository;
import com.possystem.backend.shift.service.PosTerminalSessionService;
import com.possystem.backend.user.entity.User;
import com.possystem.backend.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ShiftServiceTest {

    @Mock
    private ShiftMapper shiftMapper;

    @Mock
    private ShiftRepository shiftRepository;

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private UserService userService;

    @Mock
    private PosTerminalSessionService posTerminalSessionService;

    @InjectMocks
    private ShiftServiceImpl shiftService;

    private User testUser;

    @BeforeEach
    void setUp() {
        testUser = User.builder()
                .username("cashier01")
                .fullName("Nguyen Van A")
                .build();
        testUser.setId("user-1");
    }

    @Test
    @DisplayName("Unit Test: Mở ca làm việc thành công khi chưa có ca nào mở")
    void openShift_Success() {
        OpenShiftRequest request = OpenShiftRequest.builder()
                .openingCash(BigDecimal.valueOf(1000000))
                .note("Đầu ca sáng")
                .build();

        when(userService.getCurrentUser()).thenReturn(testUser);
        when(shiftRepository.findFirstByStatusAndTerminalIdOrderByStartTimeDesc(eq(ShiftStatus.OPEN), anyString())).thenReturn(Optional.empty());

        when(shiftRepository.save(any(Shift.class))).thenAnswer(invocation -> {
            Shift shift = invocation.getArgument(0);
            shift.setId("shift-123");
            return shift;
        });

        when(shiftMapper.toResponse(any(Shift.class))).thenAnswer(invocation -> {
            Shift shift = invocation.getArgument(0);
            return ShiftResponse.builder()
                    .shiftCode(shift.getShiftCode())
                    .status(shift.getStatus())
                    .openingCash(shift.getOpeningCash())
                    .build();
        });

        ShiftResponse response = shiftService.openShift(request);

        assertNotNull(response);
        assertEquals(ShiftStatus.OPEN, response.getStatus());
        assertEquals(BigDecimal.valueOf(1000000), response.getOpeningCash());
        assertTrue(response.getShiftCode().startsWith("SHIFT-POS1-"));
        verify(shiftRepository, times(1)).save(any(Shift.class));
    }

    @Test
    @DisplayName("Unit Test: Mã mở ca POS_2 chứa POS2")
    void openShift_Pos2_ShiftCodeContainsPos2() {
        OpenShiftRequest request = OpenShiftRequest.builder()
                .openingCash(BigDecimal.valueOf(1500000))
                .terminalId("POS_2")
                .build();

        when(userService.getCurrentUser()).thenReturn(testUser);
        when(shiftRepository.findFirstByStatusAndTerminalIdOrderByStartTimeDesc(eq(ShiftStatus.OPEN), eq("POS_2")))
                .thenReturn(Optional.empty());
        when(shiftRepository.save(any(Shift.class))).thenAnswer(inv -> inv.getArgument(0));
        when(shiftMapper.toResponse(any(Shift.class))).thenAnswer(inv -> {
            Shift s = inv.getArgument(0);
            return ShiftResponse.builder()
                    .shiftCode(s.getShiftCode())
                    .terminalId(s.getTerminalId())
                    .status(s.getStatus())
                    .build();
        });

        ShiftResponse response = shiftService.openShift(request);
        assertNotNull(response.getShiftCode());
        assertTrue(response.getShiftCode().startsWith("SHIFT-POS2-"));
    }

    @Test
    @DisplayName("Unit Test: Ném ngoại lệ khi mở ca nếu đã có ca đang OPEN")
    void openShift_AlreadyOpened_ThrowsException() {
        OpenShiftRequest request = OpenShiftRequest.builder()
                .openingCash(BigDecimal.valueOf(500000))
                .build();

        when(userService.getCurrentUser()).thenReturn(testUser);
        when(shiftRepository.findFirstByStatusAndTerminalIdOrderByStartTimeDesc(eq(ShiftStatus.OPEN), anyString()))
                .thenReturn(Optional.of(Shift.builder().status(ShiftStatus.OPEN).shiftCode("SHIFT-1").build()));

        AppException ex = assertThrows(AppException.class, () -> shiftService.openShift(request));
        assertEquals(ErrorCode.SHIFT_ALREADY_OPENED, ex.getErrorCode());
        verify(shiftRepository, never()).save(any(Shift.class));
    }

    @Test
    @DisplayName("Unit Test: Đóng ca thành công và tính chính xác chênh lệch tiền mặt")
    void closeShift_Success() {
        Shift openShift = Shift.builder()
                .shiftCode("SHIFT-20261123-001")
                .status(ShiftStatus.OPEN)
                .terminalId("POS_1")
                .openingCash(BigDecimal.valueOf(1000000))
                .startTime(LocalDateTime.now().minusHours(8))
                .openedBy(testUser)
                .build();
        openShift.setId("shift-1");

        CloseShiftRequest request = CloseShiftRequest.builder()
                .note500k(4L) // 4 * 500k = 2,000,000
                .note200k(5L) // 5 * 200k = 1,000,000
                .build();
        // Tổng tiền kiểm đếm: 3,000,000 VND

        when(userService.getCurrentUser()).thenReturn(testUser);
        when(shiftRepository.findFirstByStatusAndTerminalIdOrderByStartTimeDesc(eq(ShiftStatus.OPEN), anyString()))
                .thenReturn(Optional.of(openShift));

        // Tiền bán cash: 2,500,000, hoàn tiền cash: 500,000
        // Expected = 1,000,000 (đầu ca) + 2,500,000 (bán) - 500,000 (hoàn) = 3,000,000
        when(paymentRepository.sumCashByShiftAndTerminal(any(), any(), any())).thenReturn(BigDecimal.valueOf(2500000));
        when(paymentRepository.sumCashRefundsByTerminal(any(), any(), any())).thenReturn(BigDecimal.valueOf(500000));
        when(paymentRepository.countPaidOrdersByTerminal(any(), any(), any())).thenReturn(15L);
        when(paymentRepository.countCustomersByTerminal(any(), any(), any())).thenReturn(12L);

        when(shiftRepository.save(any(Shift.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(shiftMapper.toResponse(any(Shift.class))).thenAnswer(invocation -> {
            Shift s = invocation.getArgument(0);
            return ShiftResponse.builder()
                    .shiftCode(s.getShiftCode())
                    .status(s.getStatus())
                    .difference(s.getDifference())
                    .expectedCash(s.getExpectedCash())
                    .countedCash(s.getCountedCash())
                    .build();
        });

        ShiftResponse response = shiftService.closeShift(request);

        assertNotNull(response);
        assertEquals(BigDecimal.valueOf(3000000), response.getCountedCash());
        assertEquals(BigDecimal.valueOf(3000000), response.getExpectedCash());
        assertEquals(BigDecimal.ZERO, response.getDifference()); // Không lệch tiền
        verify(shiftRepository, times(1)).save(any(Shift.class));
    }

    @Test
    @DisplayName("Unit Test: Ném ngoại lệ khi đóng ca nếu không có ca nào đang OPEN")
    void closeShift_NoOpenShift_ThrowsException() {
        CloseShiftRequest request = CloseShiftRequest.builder().build();

        when(userService.getCurrentUser()).thenReturn(testUser);
        when(shiftRepository.findFirstByStatusAndTerminalIdOrderByStartTimeDesc(eq(ShiftStatus.OPEN), anyString())).thenReturn(Optional.empty());

        AppException ex = assertThrows(AppException.class, () -> shiftService.closeShift(request));
        assertEquals(ErrorCode.NO_OPENED_SHIFT, ex.getErrorCode());
        verify(shiftRepository, never()).save(any(Shift.class));
    }

    @Test
    @DisplayName("Unit Test: Chặn tài khoản thứ 2 lấy hoặc đóng ca nếu tài khoản khác đang giữ phiên quầy POS")
    void getCurrentShiftAndCloseShift_DifferentUserSameTerminal_ThrowsOccupied() {
        com.possystem.backend.user.entity.User otherCashier = new com.possystem.backend.user.entity.User();
        otherCashier.setId("user-999");
        otherCashier.setUsername("cashier_other");
        otherCashier.setFullName("Thu ngan khac");
        otherCashier.setRoles(java.util.Collections.emptySet());

        when(userService.getCurrentUser()).thenReturn(otherCashier);
        doThrow(new AppException(ErrorCode.POS_TERMINAL_OCCUPIED))
                .when(posTerminalSessionService).assertUserCanOperateTerminal(otherCashier, "POS_1");

        AppException getEx = assertThrows(AppException.class, () -> shiftService.getCurrentShift("POS_1"));
        assertEquals(ErrorCode.POS_TERMINAL_OCCUPIED, getEx.getErrorCode());

        Shift openShift = new Shift();
        openShift.setStatus(ShiftStatus.OPEN);
        openShift.setTerminalId("POS_1");
        openShift.setShiftCode("CA-LOCKED");
        openShift.setOpenedBy(testUser);
        when(shiftRepository.findFirstByStatusAndTerminalIdOrderByStartTimeDesc(ShiftStatus.OPEN, "POS_1"))
                .thenReturn(Optional.of(openShift));

        CloseShiftRequest closeRequest = CloseShiftRequest.builder().terminalId("POS_1").build();
        AppException closeEx = assertThrows(AppException.class, () -> shiftService.closeShift(closeRequest));
        assertEquals(ErrorCode.POS_TERMINAL_OCCUPIED, closeEx.getErrorCode());
    }

    @Test
    @DisplayName("Unit Test: Cho phép tài khoản thứ 2 tiếp quản và đóng ca khi tài khoản mở ca đã đăng xuất")
    void getCurrentShiftAndCloseShift_AfterOpenerLogout_AllowsSecondCashierTakeover() {
        com.possystem.backend.user.entity.User secondCashier = new com.possystem.backend.user.entity.User();
        secondCashier.setId("user-222");
        secondCashier.setUsername("cashier02");
        secondCashier.setFullName("Thu ngan 2");
        secondCashier.setRoles(java.util.Collections.emptySet());

        Shift openShift = Shift.builder()
                .shiftCode("SHIFT-POS1-20261204-150000")
                .terminalId("POS_1")
                .status(ShiftStatus.OPEN)
                .startTime(LocalDateTime.now().minusHours(2))
                .openingCash(BigDecimal.valueOf(1000000))
                .openedBy(testUser)
                .build();

        when(userService.getCurrentUser()).thenReturn(secondCashier);
        doNothing().when(posTerminalSessionService).assertUserCanOperateTerminal(secondCashier, "POS_1");
        when(shiftRepository.findFirstByStatusAndTerminalIdOrderByStartTimeDesc(ShiftStatus.OPEN, "POS_1"))
                .thenReturn(Optional.of(openShift));
        when(shiftMapper.toResponse(any(Shift.class))).thenAnswer(inv -> {
            Shift s = inv.getArgument(0);
            return ShiftResponse.builder()
                    .shiftCode(s.getShiftCode())
                    .terminalId(s.getTerminalId())
                    .status(s.getStatus())
                    .openedByName(s.getOpenedBy() != null ? s.getOpenedBy().getFullName() : null)
                    .closedByName(s.getClosedBy() != null ? s.getClosedBy().getFullName() : null)
                    .build();
        });

        ShiftResponse current = shiftService.getCurrentShift("POS_1");
        assertNotNull(current);
        assertEquals("SHIFT-POS1-20261204-150000", current.getShiftCode());

        when(paymentRepository.sumCashByShiftAndTerminal(any(), any(), eq("POS_1"))).thenReturn(BigDecimal.ZERO);
        when(paymentRepository.sumCashRefundsByTerminal(any(), any(), eq("POS_1"))).thenReturn(BigDecimal.ZERO);
        when(paymentRepository.countPaidOrdersByTerminal(any(), any(), eq("POS_1"))).thenReturn(0L);
        when(paymentRepository.countCustomersByTerminal(any(), any(), eq("POS_1"))).thenReturn(0L);
        when(shiftRepository.save(any(Shift.class))).thenAnswer(inv -> inv.getArgument(0));

        CloseShiftRequest closeRequest = CloseShiftRequest.builder().terminalId("POS_1").note500k(2L).build();
        ShiftResponse closed = shiftService.closeShift(closeRequest);
        assertEquals(ShiftStatus.CLOSED, closed.getStatus());
        assertEquals("Thu ngan 2", closed.getClosedByName());
    }
}
