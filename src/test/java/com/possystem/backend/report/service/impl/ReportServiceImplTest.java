package com.possystem.backend.report.service.impl;

import com.possystem.backend.common.util.mapper.ReportMapper;
import com.possystem.backend.importorder.repository.ImportOrderRepository;
import com.possystem.backend.order.repository.OrderRepository;
import com.possystem.backend.payment.repository.PaymentRepository;
import com.possystem.backend.product.repository.ProductRepository;
import com.possystem.backend.report.dto.DashboardReportResponse;
import com.possystem.backend.report.dto.TopProductDTO;
import com.possystem.backend.report.repository.ReportRepository;
import com.possystem.backend.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReportServiceImplTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ReportRepository reportRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private ImportOrderRepository importOrderRepository;

    private final ReportMapper reportMapper = Mappers.getMapper(ReportMapper.class);

    @Test
    @DisplayName("Dashboard report maps topProductsToday, topProductsWeek, and topProductsMonth safely across numeric types")
    void getDashboardReport_MapsTopProductsForAllTimeframes() {
        ReportServiceImpl service = new ReportServiceImpl(
                orderRepository,
                paymentRepository,
                userRepository,
                reportMapper,
                reportRepository,
                productRepository,
                importOrderRepository,
                null
        );

        when(paymentRepository.getRevenueBetween(any(), any())).thenReturn(BigDecimal.valueOf(100000));
        when(paymentRepository.getDailyRevenueBetween(any(), any())).thenReturn(Collections.emptyList());
        when(orderRepository.findTop10ByOrderByCreatedAtDesc()).thenReturn(Collections.emptyList());
        when(productRepository.countOutOfStock()).thenReturn(0L);
        when(productRepository.countLowStock(anyInt())).thenReturn(0L);
        when(importOrderRepository.countPendingImportOrders()).thenReturn(0L);
        when(importOrderRepository.countOverdueImportOrders(any())).thenReturn(0L);

        Object[] rowToday = new Object[]{
                "Cookie & Cream Đá Xay Socola", 2L, Double.valueOf(104000.0), "Đá Xay & Sinh Tố", null, BigDecimal.valueOf(52000), 10, "p-1"
        };
        Object[] rowWeek = new Object[]{
                "Tiramisu Cà Phê Ý", 4L, BigDecimal.valueOf(168000), "Bánh & Đồ Ăn Nhẹ", null, Double.valueOf(42000.0), 8, "p-2"
        };

        when(orderRepository.findTopSellingProductsBetween(any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(List.<Object[]>of(rowToday))
                .thenReturn(List.<Object[]>of(rowWeek, rowToday))
                .thenReturn(List.<Object[]>of(rowWeek));

        DashboardReportResponse res = service.getDashboardReport();

        assertNotNull(res);
        assertEquals(1, res.getTopProductsToday().size());
        assertEquals("Cookie & Cream Đá Xay Socola", res.getTopProductsToday().get(0).getProductName());
        assertEquals(2, res.getTopProductsToday().get(0).getQuantity());
        assertEquals(0, BigDecimal.valueOf(104000).compareTo(res.getTopProductsToday().get(0).getRevenue()));

        assertEquals(2, res.getTopProductsWeek().size());
        TopProductDTO topWeek = res.getTopProductsWeek().get(0);
        assertEquals("Tiramisu Cà Phê Ý", topWeek.getProductName());
        assertEquals(4, topWeek.getQuantity());
        assertEquals(0, BigDecimal.valueOf(168000).compareTo(topWeek.getRevenue()));

        assertEquals(1, res.getTopProductsMonth().size());
    }
}
