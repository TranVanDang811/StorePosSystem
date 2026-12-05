package com.possystem.backend.order.service.impl;

import com.possystem.backend.common.cache.CacheInvalidationService;
import com.possystem.backend.common.enums.OrderStatus;
import com.possystem.backend.common.observability.PosBusinessMetrics;
import com.possystem.backend.common.enums.ShiftStatus;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.common.outbox.event.PosEventType;
import com.possystem.backend.common.outbox.service.OutboxPublisher;
import com.possystem.backend.common.util.CurrencyUtils;
import com.possystem.backend.common.util.mapper.OrderDetailMapper;
import com.possystem.backend.common.util.mapper.OrderMapper;
import com.possystem.backend.discount.repository.DiscountRepository;
import com.possystem.backend.discount.service.DiscountService;
import com.possystem.backend.order.dto.OrderDetailRequest;
import com.possystem.backend.order.dto.OrderRequest;
import com.possystem.backend.order.dto.OrderResponse;
import com.possystem.backend.order.dto.OrderSummaryResponse;
import com.possystem.backend.order.dto.RevenueStatsResponse;
import com.possystem.backend.order.entity.OrderDetail;
import com.possystem.backend.order.entity.Orders;
import com.possystem.backend.order.repository.OrderDetailRepository;
import com.possystem.backend.order.repository.OrderRepository;
import com.possystem.backend.order.service.OrderService;
import com.possystem.backend.payment.entity.Payment;
import com.possystem.backend.payment.repository.PaymentRepository;
import com.possystem.backend.product.entity.Product;
import com.possystem.backend.product.repository.ProductRepository;
import com.possystem.backend.shift.repository.ShiftRepository;
import com.possystem.backend.user.repository.CustomerProfileRepository;
import com.possystem.backend.user.repository.UserRepository;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class OrderServiceImpl implements OrderService {
    final OrderRepository orderRepository;
    final OrderDetailRepository orderDetailRepository;
    final UserRepository userRepository;
    final ProductRepository productRepository;
    final OrderMapper orderMapper;
    final OrderDetailMapper orderDetailMapper;
    final DiscountRepository discountRepository;
    DiscountService discountService;
    CustomerProfileRepository customerProfileRepository;
    ShiftRepository shiftRepository;
    OutboxPublisher outboxPublisher;
    CacheInvalidationService cacheInvalidationService;
    PosBusinessMetrics businessMetrics;
    PaymentRepository paymentRepository;

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    @Transactional
    public OrderResponse createOrder(OrderRequest request) {

        // Kiểm tra ca làm việc đang mở (Shift Guarding) - Hỗ trợ đa quầy
        // (multi-terminal)
        if (!shiftRepository.existsByStatus(ShiftStatus.OPEN)) {
            throw new AppException(ErrorCode.NO_OPENED_SHIFT);
        }

        String terminalId = (request.getTerminalId() != null && !request.getTerminalId().isBlank())
                ? request.getTerminalId().trim().toUpperCase(java.util.Locale.ROOT)
                : "POS_1";

        // Khởi tạo đơn hàng
        Orders order = Orders.builder()
                .orderCode(generateOrderCode())
                .status(OrderStatus.PENDING)
                .terminalId(terminalId)
                .totalPrice(BigDecimal.ZERO)
                .discountAmount(BigDecimal.ZERO)
                .finalAmount(BigDecimal.ZERO)
                .build();

        // Batch fetch tất cả sản phẩm trong 1 query (tránh N+1)
        Set<String> productIds = request.getOrderDetails().stream()
                .map(OrderDetailRequest::getProductId)
                .collect(Collectors.toSet());
        Map<String, Product> productMap = productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(Product::getId, p -> p));

        // Tính tổng tiền sản phẩm
        Set<OrderDetail> orderDetails = request.getOrderDetails().stream()
                .map(detailRequest -> {
                    Product product = productMap.get(detailRequest.getProductId());
                    if (product == null) {
                        throw new AppException(ErrorCode.PRODUCT_NOT_FOUND);
                    }

                    BigDecimal totalPrice = product.getPrice()
                            .multiply(BigDecimal.valueOf(detailRequest.getQuantity()));

                    return OrderDetail.builder()
                            .order(order)
                            .product(product)
                            .quantity(detailRequest.getQuantity())
                            .totalPrice(totalPrice)
                            .price(product.getPrice())
                            .build();
                })
                .collect(Collectors.toSet());

        BigDecimal totalPrice = orderDetails.stream()
                .map(OrderDetail::getTotalPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        order.setOrderDetails(orderDetails);
        order.setTotalPrice(totalPrice);

        // Áp mã giảm giá
        discountService.applyDiscountCode(order, request.getDiscountCode());

        // Tính tiền cuối
        if (order.getFinalAmount() == null || order.getFinalAmount().compareTo(BigDecimal.ZERO) == 0) {
            BigDecimal finalAmount = order.getTotalPrice()
                    .subtract(order.getDiscountAmount() != null ? order.getDiscountAmount() : BigDecimal.ZERO);

            order.setFinalAmount(finalAmount.max(BigDecimal.ZERO));
        }

        // Lưu đơn hàng
        Orders savedOrder = orderRepository.save(order);
        OrderResponse response = orderMapper.toResponse(savedOrder);

        // Transactional Outbox: Đẩy sự kiện OrderCreated
        if (outboxPublisher != null) {
            Map<String, Object> eventPayload = new java.util.LinkedHashMap<>();
            eventPayload.put("orderId", savedOrder.getId());
            eventPayload.put("orderCode", savedOrder.getOrderCode());
            eventPayload.put("status", savedOrder.getStatus().name());
            eventPayload.put("totalPrice", savedOrder.getTotalPrice());
            eventPayload.put("discountCode", savedOrder.getDiscountCode());
            eventPayload.put("discountAmount", savedOrder.getDiscountAmount());
            eventPayload.put("finalAmount", savedOrder.getFinalAmount());
            eventPayload.put("itemCount",
                    savedOrder.getOrderDetails() != null ? savedOrder.getOrderDetails().size() : 0);
            outboxPublisher.publish(
                    "ORDER",
                    savedOrder.getId(),
                    PosEventType.ORDER_CREATED,
                    "order:" + savedOrder.getId(),
                    savedOrder.getOrderCode(),
                    eventPayload);
        }

        if (cacheInvalidationService != null) {
            boolean discountUsed = request.getDiscountCode() != null && !request.getDiscountCode().isBlank();
            cacheInvalidationService.evictAfterOrderMutation(discountUsed);
        }

        if (businessMetrics != null) {
            businessMetrics.recordOrderCreated(savedOrder.getFinalAmount());
        }

        // Response
        return response;
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public Page<OrderResponse> getAllOrders(int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        return enrichTerminalIds(orderRepository.findAll(pageable)
                .map(orderMapper::toResponse));
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public Page<OrderResponse> getOrders(
            int page,
            int size,
            String fromDate,
            String toDate,
            String status,
            String keyword) {
        return getOrders(page, size, fromDate, toDate, status, keyword, null);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public Page<OrderResponse> getOrders(
            int page,
            int size,
            String fromDate,
            String toDate,
            String status,
            String keyword,
            String terminalId) {
        LocalDateTime from = null;
        LocalDateTime to = null;

        if (fromDate != null && !fromDate.isBlank()) {
            from = LocalDate.parse(fromDate).atStartOfDay();
        }

        if (toDate != null && !toDate.isBlank()) {
            to = LocalDate.parse(toDate).atTime(23, 59, 59, 999999999);
        }

        OrderStatus orderStatus = null;
        if (status != null && !status.isBlank()) {
            try {
                orderStatus = OrderStatus.valueOf(status);
            } catch (Exception ignored) {
            }
        }

        String normalizedTerminal = normalizeTerminalFilter(terminalId);
        Pageable pageable = PageRequest.of(page, size);

        return enrichTerminalIds(orderRepository.filterOrders(
                from,
                to,
                orderStatus,
                keyword,
                normalizedTerminal,
                pageable).map(orderMapper::toResponse));
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public OrderSummaryResponse getOrderSummary(
            String fromDate,
            String toDate,
            String status,
            String keyword) {
        return getOrderSummary(fromDate, toDate, status, keyword, null);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public OrderSummaryResponse getOrderSummary(
            String fromDate,
            String toDate,
            String status,
            String keyword,
            String terminalId) {
        LocalDateTime from = null;
        LocalDateTime to = null;

        if (fromDate != null && !fromDate.isBlank()) {
            from = LocalDate.parse(fromDate).atStartOfDay();
        }

        if (toDate != null && !toDate.isBlank()) {
            to = LocalDate.parse(toDate).atTime(23, 59, 59, 999999999);
        }

        OrderStatus orderStatus = null;
        if (status != null && !status.isBlank()) {
            try {
                orderStatus = OrderStatus.valueOf(status);
            } catch (Exception ignored) {
            }
        }

        String normalizedTerminal = normalizeTerminalFilter(terminalId);
        Object statsObj = orderRepository.getOrderSummaryStats(from, to, orderStatus, keyword, normalizedTerminal);

        Object[] row = null;
        if (statsObj instanceof Object[]) {
            row = (Object[]) statsObj;
        } else if (statsObj instanceof List<?> list && !list.isEmpty()) {
            Object first = list.get(0);
            if (first instanceof Object[]) {
                row = (Object[]) first;
            }
        }

        if (row != null && row.length >= 6) {
            return OrderSummaryResponse.builder()
                    .totalOrders(row[0] != null ? ((Number) row[0]).longValue() : 0L)
                    .paidOrders(row[1] != null ? ((Number) row[1]).longValue() : 0L)
                    .pendingOrders(row[2] != null ? ((Number) row[2]).longValue() : 0L)
                    .holdOrders(row[3] != null ? ((Number) row[3]).longValue() : 0L)
                    .canceledOrders(row[4] != null ? ((Number) row[4]).longValue() : 0L)
                    .totalRevenue(CurrencyUtils.toBigDecimal(row[5]))
                    .build();
        }

        return OrderSummaryResponse.builder()
                .totalOrders(0L)
                .paidOrders(0L)
                .pendingOrders(0L)
                .holdOrders(0L)
                .canceledOrders(0L)
                .totalRevenue(BigDecimal.ZERO)
                .build();
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public OrderResponse getOrderById(String orderId) {
        Orders order = orderRepository.findById(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_EXISTED));

        OrderResponse response = orderMapper.toResponse(order);
        if (response != null && (response.getTerminalId() == null || response.getTerminalId().isBlank())
                && paymentRepository != null) {
            Payment payment = paymentRepository.findByOrder_Id(order.getId());
            if (payment != null && payment.getTerminalId() != null) {
                response.setTerminalId(payment.getTerminalId());
            }
        }
        return response;
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional
    public void deleteOrder(String orderId) {
        Orders order = orderRepository.findById(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_EXISTED));

        if (order.getStatus() == OrderStatus.PAID) {
            throw new AppException(ErrorCode.ORDER_ALREADY_PAID,
                    "Không thể xóa đơn hàng đã thanh toán. Hãy thực hiện quy trình hoàn trả hợp lệ.");
        }

        orderRepository.delete(order);
        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictAfterOrderMutation(false);
        }
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    @Transactional
    public OrderResponse cancelOrder(String orderId, String reason) {
        Orders order = orderRepository.findById(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_EXISTED));

        if (order.getStatus() == OrderStatus.PAID || order.getStatus() == OrderStatus.CANCELED) {
            throw new AppException(ErrorCode.CANNOT_CANCEL_ORDER);
        }

        order.setStatus(OrderStatus.CANCELED);
        Orders savedOrder = orderRepository.save(order);
        OrderResponse response = orderMapper.toResponse(savedOrder);

        if (outboxPublisher != null) {
            Map<String, Object> eventPayload = new java.util.LinkedHashMap<>();
            eventPayload.put("orderId", savedOrder.getId());
            eventPayload.put("orderCode", savedOrder.getOrderCode());
            eventPayload.put("finalAmount", savedOrder.getFinalAmount());
            eventPayload.put("status", savedOrder.getStatus().name());
            eventPayload.put("reason", reason != null && !reason.isBlank() ? reason : "CASHIER_CANCELLED");
            outboxPublisher.publish(
                    "ORDER",
                    savedOrder.getId(),
                    PosEventType.ORDER_CANCELLED,
                    "order:" + savedOrder.getId(),
                    savedOrder.getOrderCode(),
                    eventPayload);
        }

        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictAfterOrderMutation(false);
        }
        if (businessMetrics != null) {
            businessMetrics.recordOrderCancelled(reason != null && !reason.isBlank() ? reason : "CASHIER_CANCELLED");
        }
        return response;
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    public List<OrderResponse> getOrdersByDateRange(LocalDateTime start, LocalDateTime end, OrderStatus status) {
        List<Orders> orders = orderRepository.findAllByCreatedAtBetween(start, end);

        if (status != null) {
            orders = orders.stream()
                    .filter(order -> order.getStatus() == status)
                    .toList();
        }

        return orders.stream()
                .map(orderMapper::toResponse)
                .toList();
    }

    // py
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    public RevenueStatsResponse getRevenueStats(LocalDateTime start, LocalDateTime end) {
        List<Orders> orders = orderRepository.findAllByCreatedAtBetween(start, end).stream()
                .filter(order -> order.getStatus().name().equals("PAID"))
                .toList();

        BigDecimal totalRevenue = orders.stream()
                .map(Orders::getFinalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        int totalProductsSold = orders.stream()
                .flatMap(order -> order.getOrderDetails().stream())
                .mapToInt(OrderDetail::getQuantity)
                .sum();

        return new RevenueStatsResponse((long) orders.size(), totalRevenue, totalProductsSold);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    @Transactional
    public void holdOrder(String orderId) {

        Orders order = orderRepository.findById(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_EXISTED));

        order.setStatus(OrderStatus.HOLD);

        orderRepository.save(order);
        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictAfterOrderMutation(false);
        }
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    @Transactional
    public OrderResponse updateOrder(String orderId, OrderRequest request) {

        Orders order = orderRepository.findById(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_EXISTED));

        if (order.getStatus() == OrderStatus.PAID) {
            throw new AppException(ErrorCode.ORDER_ALREADY_PAID);
        }

        order.getOrderDetails().clear();

        Set<OrderDetail> details = request.getOrderDetails()
                .stream()
                .map(d -> {
                    Product product = productRepository.findById(d.getProductId())
                            .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_NOT_FOUND));

                    BigDecimal itemTotal = product.getPrice()
                            .multiply(BigDecimal.valueOf(d.getQuantity()));

                    return OrderDetail.builder()
                            .order(order)
                            .product(product)
                            .quantity(d.getQuantity())
                            .totalPrice(itemTotal)
                            .price(product.getPrice())
                            .build();
                }).collect(Collectors.toSet());

        order.setOrderDetails(details);

        BigDecimal totalPrice = details.stream()
                .map(OrderDetail::getTotalPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        order.setTotalPrice(totalPrice);

        if (request.getDiscountCode() != null && !request.getDiscountCode().isBlank()) {
            discountService.applyDiscountCode(order, request.getDiscountCode());
        }

        BigDecimal discountAmount = order.getDiscountAmount() != null ? order.getDiscountAmount() : BigDecimal.ZERO;
        BigDecimal finalAmount = order.getTotalPrice().subtract(discountAmount);
        order.setFinalAmount(finalAmount.max(BigDecimal.ZERO));

        OrderResponse savedResponse = orderMapper.toResponse(orderRepository.save(order));
        if (cacheInvalidationService != null) {
            boolean discountUsed = request.getDiscountCode() != null && !request.getDiscountCode().isBlank();
            cacheInvalidationService.evictAfterOrderMutation(discountUsed);
        }
        return savedResponse;
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    public Page<OrderResponse> getOrdersByStatus(OrderStatus status, int page, int size) {

        Pageable pageable = PageRequest.of(page, size);

        return orderRepository
                .findByStatus(status, pageable)
                .map(orderMapper::toResponse);
    }

    private Page<OrderResponse> enrichTerminalIds(Page<OrderResponse> page) {
        if (page == null || page.isEmpty() || paymentRepository == null) {
            return page;
        }
        List<String> missingIds = page.getContent().stream()
                .filter(o -> o.getId() != null && (o.getTerminalId() == null || o.getTerminalId().isBlank()))
                .map(OrderResponse::getId)
                .toList();
        if (missingIds.isEmpty()) {
            return page;
        }
        Map<String, String> terminalByOrderId = new java.util.HashMap<>();
        for (Payment p : paymentRepository.findByOrder_IdIn(missingIds)) {
            if (p.getOrder() != null && p.getOrder().getId() != null && p.getTerminalId() != null) {
                terminalByOrderId.putIfAbsent(p.getOrder().getId(), p.getTerminalId());
            }
        }
        for (OrderResponse o : page.getContent()) {
            if ((o.getTerminalId() == null || o.getTerminalId().isBlank()) && o.getId() != null) {
                String term = terminalByOrderId.get(o.getId());
                if (term != null) {
                    o.setTerminalId(term);
                }
            }
        }
        return page;
    }

    private String normalizeTerminalFilter(String terminalId) {
        if (terminalId == null || terminalId.isBlank() || "ALL".equalsIgnoreCase(terminalId.trim())) {
            return null;
        }
        return terminalId.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private String generateOrderCode() {
        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HHmmss"));
        String randomSuffix = java.util.UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        return "ORD-" + date + "-" + time + "-" + randomSuffix;
    }
}
