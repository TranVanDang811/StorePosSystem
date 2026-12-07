package com.possystem.backend.payment.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.possystem.backend.common.enums.OrderStatus;
import com.possystem.backend.common.enums.PaymentMethod;
import com.possystem.backend.common.enums.PaymentStatus;
import com.possystem.backend.common.enums.ProductType;
import com.possystem.backend.common.enums.ShiftStatus;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.common.util.mapper.OrderMapper;
import com.possystem.backend.common.util.mapper.PaymentMapper;
import com.possystem.backend.discount.service.DiscountService;
import com.possystem.backend.order.entity.OrderDetail;
import com.possystem.backend.order.entity.Orders;
import com.possystem.backend.order.repository.OrderRepository;
import com.possystem.backend.payment.dto.PaymentRequest;
import com.possystem.backend.payment.dto.PaymentResponse;
import com.possystem.backend.payment.entity.Payment;
import com.possystem.backend.payment.repository.PaymentRepository;
import com.possystem.backend.product.entity.Product;
import com.possystem.backend.product.entity.ProductRecipe;
import com.possystem.backend.product.entity.StockMovement;
import com.possystem.backend.product.repository.ProductRecipeRepository;
import com.possystem.backend.product.repository.ProductRepository;
import com.possystem.backend.product.repository.StockMovementRepository;
import com.possystem.backend.shift.entity.Shift;
import com.possystem.backend.shift.repository.ShiftRepository;
import com.possystem.backend.common.outbox.event.PosEventType;
import com.possystem.backend.common.outbox.service.OutboxPublisher;
import com.possystem.backend.payment.util.ThermalReceiptRenderer;
import com.possystem.backend.role.entity.Role;
import com.possystem.backend.role.repository.RoleRepository;
import com.possystem.backend.user.dto.CustomerHistoryResponse;
import com.possystem.backend.user.dto.LoyaltyAdjustmentRequest;
import com.possystem.backend.user.entity.CustomerProfile;
import com.possystem.backend.user.entity.EmployeeProfile;
import com.possystem.backend.user.entity.LoyaltyTransaction;
import com.possystem.backend.user.entity.User;
import com.possystem.backend.user.repository.CustomerProfileRepository;
import com.possystem.backend.user.repository.LoyaltyTransactionRepository;
import com.possystem.backend.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private PaymentMapper paymentMapper;

    @Mock
    private OrderMapper orderMapper;

    @Mock
    private UserRepository userRepository;

    @Mock
    private CustomerProfileRepository customerProfileRepository;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private DiscountService discountService;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private ShiftRepository shiftRepository;

    @Mock
    private StockMovementRepository stockMovementRepository;

    @Mock
    private LoyaltyTransactionRepository loyaltyTransactionRepository;

    @Mock
    private OutboxPublisher outboxPublisher;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private ProductRecipeRepository productRecipeRepository;

    @InjectMocks
    private PaymentServiceImpl paymentService;

    private Orders testOrder;
    private Product testProduct;
    private OrderDetail testDetail;

    @BeforeEach
    void setUp() {
        testProduct = Product.builder()
                .productCode("PROD-01")
                .name("Trà đào cam sả")
                .price(BigDecimal.valueOf(35000))
                .stock(10)
                .build();
        testProduct.setId("prod-1");

        testOrder = Orders.builder()
                .orderCode("ORD-101")
                .status(OrderStatus.PENDING)
                .totalPrice(BigDecimal.valueOf(70000))
                .finalAmount(BigDecimal.valueOf(70000))
                .build();
        testOrder.setId("order-1");

        testDetail = OrderDetail.builder()
                .order(testOrder)
                .product(testProduct)
                .quantity(2)
                .totalPrice(BigDecimal.valueOf(70000))
                .build();

        testOrder.setOrderDetails(Set.of(testDetail));
        ReflectionTestUtils.setField(paymentService, "roleRepository", roleRepository);
        ReflectionTestUtils.setField(paymentService, "productRecipeRepository", productRecipeRepository);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Unit Test (Shift Guard): Chặn thanh toán nếu chưa có ca làm việc mở")
    void createPayment_NoOpenedShift_ThrowsException() {
        PaymentRequest request = PaymentRequest.builder()
                .orderId("order-1")
                .method(PaymentMethod.CASH)
                .cashReceived(BigDecimal.valueOf(100000))
                .build();

        when(shiftRepository.existsByStatus(ShiftStatus.OPEN)).thenReturn(false);

        AppException ex = assertThrows(AppException.class, () -> paymentService.createPayment(request));
        assertEquals(ErrorCode.NO_OPENED_SHIFT, ex.getErrorCode());
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    @DisplayName("Unit Test: Thanh toán tiền mặt thành công, trừ tồn kho và cập nhật đơn sang PAID")
    void createPayment_Success() {
        PaymentRequest request = PaymentRequest.builder()
                .orderId("order-1")
                .method(PaymentMethod.CASH)
                .cashReceived(BigDecimal.valueOf(100000))
                .build();

        when(shiftRepository.existsByStatus(ShiftStatus.OPEN)).thenReturn(true);
        when(orderRepository.findById("order-1")).thenReturn(Optional.of(testOrder));
        when(paymentRepository.findByOrder_Id("order-1")).thenReturn(null);
        when(productRepository.findAllByIdWithLock(any())).thenReturn(java.util.List.of(testProduct));
        when(productRepository.findAllByIdWithLock(any())).thenReturn(java.util.List.of(testProduct));

        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentMapper.toPaymentResponse(any(Payment.class))).thenAnswer(invocation -> {
            Payment p = invocation.getArgument(0);
            return PaymentResponse.builder()
                    .amount(p.getAmount())
                    .status(p.getStatus())
                    .cashReceived(p.getCashReceived())
                    .changeAmount(p.getChangeAmount())
                    .build();
        });

        PaymentResponse response = paymentService.createPayment(request);

        assertNotNull(response);
        assertEquals(BigDecimal.valueOf(70000), response.getAmount());
        assertEquals(BigDecimal.valueOf(30000), response.getChangeAmount());
        assertEquals(OrderStatus.PAID, testOrder.getStatus());
        assertEquals(8, testProduct.getStock()); // Tồn kho ban đầu 10 - 2 = 8

        verify(productRepository, times(1)).save(testProduct);
        verify(orderRepository, times(1)).save(testOrder);
        verify(paymentRepository, times(1)).save(any(Payment.class));
    }

    @Test
    @DisplayName("Unit Test: Ném ngoại lệ khi tồn kho không đủ để thanh toán")
    void createPayment_OutOfStock_ThrowsException() {
        testProduct.setStock(1); // Chỉ còn 1 cái trong kho nhưng đơn mua 2
        PaymentRequest request = PaymentRequest.builder()
                .orderId("order-1")
                .method(PaymentMethod.CASH)
                .cashReceived(BigDecimal.valueOf(100000))
                .build();

        when(shiftRepository.existsByStatus(ShiftStatus.OPEN)).thenReturn(true);
        when(orderRepository.findById("order-1")).thenReturn(Optional.of(testOrder));
        when(paymentRepository.findByOrder_Id("order-1")).thenReturn(null);
        when(productRepository.findAllByIdWithLock(any())).thenReturn(java.util.List.of(testProduct));
        when(productRepository.findAllByIdWithLock(any())).thenReturn(java.util.List.of(testProduct));

        AppException ex = assertThrows(AppException.class, () -> paymentService.createPayment(request));
        assertEquals(ErrorCode.PRODUCT_OUT_OF_STOCK, ex.getErrorCode());
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    @DisplayName("Unit Test: Nhân viên mua hàng tự dùng SĐT sẽ tự kích hoạt thẻ thành viên, tích điểm và ghi audit tự tích điểm")
    void createPayment_EmployeeSelfPurchase_AutoActivatesProfileEarnsPointsAndLogsAudit() {
        Role employeeRole = Role.builder().name("EMPLOYEE").build();
        Role customerRole = Role.builder().name("CUSTOMER").build();

        User employee = User.builder()
                .username("100001")
                .fullName("Tran Van Dang")
                .phone("0366415525")
                .roles(Set.of(employeeRole))
                .employeeProfile(EmployeeProfile.builder().id("ep-1").position("Thu ngân").build())
                .customerProfile(null)
                .build();
        employee.setId("emp-100001");

        testOrder.setTotalPrice(BigDecimal.valueOf(100000));
        testOrder.setFinalAmount(BigDecimal.valueOf(100000));

        PaymentRequest request = PaymentRequest.builder()
                .orderId("order-1")
                .method(PaymentMethod.CASH)
                .cashReceived(BigDecimal.valueOf(100000))
                .userPhone("0366415525")
                .usedPoints(0)
                .build();

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("100001", "N/A", List.of())
        );

        when(shiftRepository.existsByStatus(ShiftStatus.OPEN)).thenReturn(true);
        when(orderRepository.findById("order-1")).thenReturn(Optional.of(testOrder));
        when(paymentRepository.findByOrder_Id("order-1")).thenReturn(null);
        when(productRepository.findAllByIdWithLock(any())).thenReturn(List.of(testProduct));
        when(userRepository.findAllByPhone("0366415525")).thenReturn(List.of(employee));
        when(roleRepository.findByName("CUSTOMER")).thenReturn(Optional.of(customerRole));

        when(customerProfileRepository.save(any(CustomerProfile.class))).thenAnswer(invocation -> {
            CustomerProfile cp = invocation.getArgument(0);
            if (cp.getId() == null) {
                cp.setId("cp-auto-1");
            }
            return cp;
        });
        when(customerProfileRepository.findByIdWithLock("cp-auto-1"))
                .thenAnswer(invocation -> Optional.of(employee.getCustomerProfile()));

        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> {
            Payment p = invocation.getArgument(0);
            p.setId("pay-self-1");
            return p;
        });
        when(paymentMapper.toPaymentResponse(any(Payment.class))).thenAnswer(invocation -> {
            Payment p = invocation.getArgument(0);
            return PaymentResponse.builder()
                    .id(p.getId())
                    .amount(p.getAmount())
                    .status(p.getStatus())
                    .earnedPoints(p.getEarnedPoints())
                    .build();
        });

        PaymentResponse response = paymentService.createPayment(request);

        assertNotNull(response);
        assertEquals(1000, response.getEarnedPoints());
        assertNotNull(employee.getCustomerProfile());
        assertEquals(1000, employee.getCustomerProfile().getLoyaltyPoints());
        assertTrue(employee.getRoles().stream().anyMatch(r -> "CUSTOMER".equals(r.getName())));

        verify(loyaltyTransactionRepository, times(1)).save(any());
        verify(outboxPublisher, times(1)).publishInCurrentTransaction(
                eq("LOYALTY"),
                eq("cp-auto-1"),
                eq(PosEventType.LOYALTY_POINTS_EARNED),
                any(),
                any(),
                any()
        );
        verify(outboxPublisher, times(1)).publishInCurrentTransaction(
                eq("LOYALTY"),
                eq("cp-auto-1"),
                eq(PosEventType.SELF_LOYALTY_PURCHASE),
                any(),
                any(),
                any()
        );
    }

    @Test
    @DisplayName("Unit Test (Anti-Fraud): Chặn và ghi CRITICAL alert khi nhân viên tự tích điểm quá 2 đơn/ngày")
    void createPayment_SelfLoyaltyDailyLimitExceeded_BlocksAndPublishesFraudAlert() {
        User employee = User.builder()
                .username("100001")
                .fullName("Tran Van Dang")
                .phone("0366415525")
                .customerProfile(CustomerProfile.builder().id("cp-1").loyaltyPoints(100).membershipLevel("SILVER").build())
                .build();
        employee.setId("emp-100001");

        PaymentRequest request = PaymentRequest.builder()
                .orderId("order-1")
                .method(PaymentMethod.CASH)
                .cashReceived(BigDecimal.valueOf(100000))
                .userPhone("0366415525")
                .build();

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("100001", "N/A", List.of())
        );

        when(shiftRepository.existsByStatus(ShiftStatus.OPEN)).thenReturn(true);
        when(orderRepository.findById("order-1")).thenReturn(Optional.of(testOrder));
        when(paymentRepository.findByOrder_Id("order-1")).thenReturn(null);
        when(userRepository.findAllByPhone("0366415525")).thenReturn(List.of(employee));
        when(paymentRepository.countByUser_IdAndStatusAndPaymentDateBetween(
                eq("emp-100001"), eq(PaymentStatus.SUCCESS), any(), any()))
                .thenReturn(2L);

        AppException ex = assertThrows(AppException.class, () -> paymentService.createPayment(request));
        assertEquals(ErrorCode.SELF_LOYALTY_DAILY_LIMIT_EXCEEDED, ex.getErrorCode());

        verify(paymentRepository, never()).save(any(Payment.class));
        verify(outboxPublisher, times(1)).publishFailureInNewTransaction(
                eq("LOYALTY"),
                eq("emp-100001"),
                eq(PosEventType.LOYALTY_FRAUD_SUSPECTED),
                any(),
                any(),
                any()
        );
    }

    @Test
    @DisplayName("Unit Test (Anti-Fraud): Chặn và ghi CRITICAL alert khi 1 SĐT tích điểm quá 4 đơn/ngày")
    void createPayment_PhoneVelocityLimitExceeded_BlocksAndPublishesFraudAlert() {
        User externalCustomer = User.builder()
                .username(null)
                .fullName("Khach Quen")
                .phone("0988776655")
                .customerProfile(CustomerProfile.builder().id("cp-2").loyaltyPoints(200).membershipLevel("SILVER").build())
                .build();
        externalCustomer.setId("cust-2");

        PaymentRequest request = PaymentRequest.builder()
                .orderId("order-1")
                .method(PaymentMethod.CASH)
                .cashReceived(BigDecimal.valueOf(100000))
                .userPhone("0988776655")
                .build();

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("cashier01", "N/A", List.of())
        );

        when(shiftRepository.existsByStatus(ShiftStatus.OPEN)).thenReturn(true);
        when(orderRepository.findById("order-1")).thenReturn(Optional.of(testOrder));
        when(paymentRepository.findByOrder_Id("order-1")).thenReturn(null);
        when(userRepository.findAllByPhone("0988776655")).thenReturn(List.of(externalCustomer));
        when(paymentRepository.countByUser_IdAndStatusAndPaymentDateBetween(
                eq("cust-2"), eq(PaymentStatus.SUCCESS), any(), any()))
                .thenReturn(4L);

        AppException ex = assertThrows(AppException.class, () -> paymentService.createPayment(request));
        assertEquals(ErrorCode.LOYALTY_DAILY_LIMIT_EXCEEDED, ex.getErrorCode());

        verify(paymentRepository, never()).save(any(Payment.class));
        verify(outboxPublisher, times(1)).publishFailureInNewTransaction(
                eq("LOYALTY"),
                eq("cust-2"),
                eq(PosEventType.LOYALTY_FRAUD_SUSPECTED),
                any(),
                any(),
                any()
        );
    }

    @Test
    @DisplayName("Unit Test (Thu hồi điểm): Quản lý trừ điểm gian lận cập nhật số dư, hạ hạng, lưu ADJUSTMENT và ghi audit")
    void adjustLoyaltyPoints_RevokeFraudPoints_UpdatesBalanceTierAndLogsAudit() {
        CustomerProfile cp = CustomerProfile.builder()
                .id("cp-gold")
                .loyaltyPoints(550)
                .membershipLevel("GOLD")
                .build();
        User target = User.builder()
                .username("100001")
                .fullName("Tran Van Dang")
                .phone("0366415525")
                .customerProfile(cp)
                .build();
        target.setId("emp-100001");
        cp.setUser(target);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "admin",
                        "N/A",
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))
                )
        );

        when(userRepository.findById("emp-100001")).thenReturn(Optional.of(target));
        when(customerProfileRepository.findByIdWithLock("cp-gold")).thenReturn(Optional.of(cp));
        when(customerProfileRepository.save(any(CustomerProfile.class))).thenAnswer(inv -> inv.getArgument(0));
        when(loyaltyTransactionRepository.save(any(LoyaltyTransaction.class))).thenAnswer(inv -> inv.getArgument(0));
        when(paymentRepository.getCustomerSpendingStats("emp-100001")).thenReturn(new Object[]{3L, BigDecimal.valueOf(250000), null});

        CustomerHistoryResponse stats = paymentService.adjustLoyaltyPoints(
                "emp-100001",
                LoyaltyAdjustmentRequest.builder()
                        .pointsChange(-500)
                        .reason("Thu hoi diem tich ho khach vang lai")
                        .build()
        );

        assertEquals(50, cp.getLoyaltyPoints());
        assertEquals("MEMBER", cp.getMembershipLevel());
        assertEquals(50, stats.getLoyaltyPoints());
        assertEquals("MEMBER", stats.getMembershipLevel());

        verify(loyaltyTransactionRepository, times(1)).save(argThat(tx ->
                "ADJUSTMENT".equals(tx.getTransactionType())
                        && tx.getPointsChange() == -500
                        && tx.getBalanceAfter() == 50
        ));
        verify(outboxPublisher, times(1)).publishInCurrentTransaction(
                eq("LOYALTY"),
                eq("cp-gold"),
                eq(PosEventType.LOYALTY_POINTS_ADJUSTED),
                any(),
                any(),
                any()
        );
    }

    @Test
    @DisplayName("Unit Test (Hóa đơn K80): Hiển thị SĐT đã che 3 số giữa và số điểm tích lũy trên bill nhiệt")
    void thermalReceipt_MasksPhoneAndShowsEarnedPoints() {
        PaymentResponse payment = PaymentResponse.builder()
                .amount(BigDecimal.valueOf(100000))
                .method(PaymentMethod.CASH)
                .paymentDate(LocalDateTime.of(2026, 12, 7, 18, 30))
                .transactionId("TXN-TEST-01")
                .cashReceived(BigDecimal.valueOf(100000))
                .changeAmount(BigDecimal.ZERO)
                .fullName("Tran Van Dang")
                .userPhone("0366415525")
                .earnedPoints(1000)
                .usedPoints(0)
                .build();
        com.possystem.backend.order.dto.OrderResponse orderRes = com.possystem.backend.order.dto.OrderResponse.builder()
                .orderCode("ORD-TEST-01")
                .totalPrice(BigDecimal.valueOf(100000))
                .finalAmount(BigDecimal.valueOf(100000))
                .discountAmount(BigDecimal.ZERO)
                .orderDetails(List.of())
                .build();

        String html = ThermalReceiptRenderer.render(payment, orderRes, "cashier01");

        assertTrue(html.contains("0366***525"));
        assertFalse(html.contains("0366415525"));
        assertTrue(html.contains("+1000 diem"));
    }

    @Test
    @DisplayName("Unit Test (Món chế biến BOM): Bán món pha chế trừ kho nguyên liệu theo phần lẻ fractionalUsed & rollover đơn vị kho")
    void createPayment_PreparedProductWithRecipe_DeductsIngredientsAndHandlesFractionalRollover() {
        Product preparedDrink = Product.builder()
                .productCode("110001")
                .name("Cà Phê Đen Đá")
                .productType(ProductType.PREPARED)
                .price(BigDecimal.valueOf(25000))
                .stock(0)
                .status(com.possystem.backend.common.enums.ProductStatus.ACTIVE)
                .build();
        preparedDrink.setId("drink-1");

        Product coffeeBean = Product.builder()
                .productCode("990001")
                .name("Cà Phê Hạt Robusta (kg)")
                .productType(ProductType.INGREDIENT)
                .unit("kg")
                .recipeUnit("g")
                .conversionFactor(BigDecimal.valueOf(1000))
                .fractionalUsed(new BigDecimal("980.000"))
                .stock(10)
                .status(com.possystem.backend.common.enums.ProductStatus.ACTIVE)
                .build();
        coffeeBean.setId("ing-coffee");

        ProductRecipe recipe = ProductRecipe.builder()
                .product(preparedDrink)
                .ingredient(coffeeBean)
                .quantityRequired(BigDecimal.valueOf(20))
                .unit("g")
                .build();

        OrderDetail drinkDetail = OrderDetail.builder()
                .order(testOrder)
                .product(preparedDrink)
                .quantity(2) // 2 * 20g = 40g -> 980 + 40 = 1020g -> trừ 1 kg, dư 20g
                .totalPrice(BigDecimal.valueOf(50000))
                .build();
        testOrder.setOrderDetails(Set.of(drinkDetail));
        testOrder.setTotalPrice(BigDecimal.valueOf(50000));
        testOrder.setFinalAmount(BigDecimal.valueOf(50000));

        PaymentRequest request = PaymentRequest.builder()
                .orderId("order-1")
                .method(PaymentMethod.CASH)
                .cashReceived(BigDecimal.valueOf(50000))
                .build();

        when(shiftRepository.existsByStatus(ShiftStatus.OPEN)).thenReturn(true);
        when(orderRepository.findById("order-1")).thenReturn(Optional.of(testOrder));
        when(paymentRepository.findByOrder_Id("order-1")).thenReturn(null);
        when(productRepository.findAllByIdWithLock(argThat(ids -> ids != null && ids.contains("drink-1"))))
                .thenReturn(List.of(preparedDrink));
        when(productRecipeRepository.findByProduct_IdIn(argThat(ids -> ids != null && ids.contains("drink-1"))))
                .thenReturn(List.of(recipe));
        when(productRepository.findAllByIdWithLock(argThat(ids -> ids != null && ids.contains("ing-coffee"))))
                .thenReturn(List.of(coffeeBean));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            p.setId("pay-bom-1");
            return p;
        });
        when(paymentMapper.toPaymentResponse(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            return PaymentResponse.builder().id(p.getId()).amount(p.getAmount()).status(p.getStatus()).build();
        });

        PaymentResponse res = paymentService.createPayment(request);

        assertNotNull(res);
        assertEquals(0, preparedDrink.getStock(), "Món chế biến không bị trừ stock trực tiếp");
        assertEquals(9, coffeeBean.getStock(), "10kg - 1kg rollover = 9kg");
        assertEquals(0, new BigDecimal("20.000").compareTo(coffeeBean.getFractionalUsed()));

        verify(stockMovementRepository, times(1)).save(argThat((StockMovement m) ->
                "RECIPE_SALE".equals(m.getMovementType())
                        && m.getQuantityBefore() == 10
                        && m.getQuantityChange() == -1
                        && m.getQuantityAfter() == 9
        ));
    }

    @Test
    @DisplayName("Unit Test (Món chế biến BOM): Chặn thanh toán nếu nguyên liệu trong công thức không đủ")
    void createPayment_PreparedProductIngredientInsufficient_ThrowsOutOfStock() {
        Product preparedDrink = Product.builder()
                .productCode("110001")
                .name("Cà Phê Đen Đá")
                .productType(ProductType.PREPARED)
                .stock(0)
                .build();
        preparedDrink.setId("drink-1");

        Product coffeeBean = Product.builder()
                .productCode("990001")
                .name("Cà Phê Hạt Robusta (kg)")
                .productType(ProductType.INGREDIENT)
                .unit("kg")
                .recipeUnit("g")
                .conversionFactor(BigDecimal.valueOf(1000))
                .fractionalUsed(new BigDecimal("990.000")) // còn đúng 10g
                .stock(1)
                .build();
        coffeeBean.setId("ing-coffee");

        ProductRecipe recipe = ProductRecipe.builder()
                .product(preparedDrink)
                .ingredient(coffeeBean)
                .quantityRequired(BigDecimal.valueOf(20)) // cần 20g > 10g
                .unit("g")
                .build();

        OrderDetail drinkDetail = OrderDetail.builder()
                .order(testOrder)
                .product(preparedDrink)
                .quantity(1)
                .totalPrice(BigDecimal.valueOf(25000))
                .build();
        testOrder.setOrderDetails(Set.of(drinkDetail));

        PaymentRequest request = PaymentRequest.builder()
                .orderId("order-1")
                .method(PaymentMethod.CASH)
                .cashReceived(BigDecimal.valueOf(50000))
                .build();

        when(shiftRepository.existsByStatus(ShiftStatus.OPEN)).thenReturn(true);
        when(orderRepository.findById("order-1")).thenReturn(Optional.of(testOrder));
        when(paymentRepository.findByOrder_Id("order-1")).thenReturn(null);
        when(productRepository.findAllByIdWithLock(argThat(ids -> ids != null && ids.contains("drink-1"))))
                .thenReturn(List.of(preparedDrink));
        when(productRecipeRepository.findByProduct_IdIn(argThat(ids -> ids != null && ids.contains("drink-1"))))
                .thenReturn(List.of(recipe));
        when(productRepository.findAllByIdWithLock(argThat(ids -> ids != null && ids.contains("ing-coffee"))))
                .thenReturn(List.of(coffeeBean));

        AppException ex = assertThrows(AppException.class, () -> paymentService.createPayment(request));
        assertEquals(ErrorCode.PRODUCT_OUT_OF_STOCK, ex.getErrorCode());
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    @DisplayName("Unit Test (Hoàn tiền & Loyalty): Hoàn 1 phần đơn có voucher/điểm phân bổ đúng net refund và thu hồi điểm tương ứng")
    void refundItems_WithVoucherAndPoints_ProratesRefundAndClawsBackLoyaltyPoints() {
        CustomerProfile cp = CustomerProfile.builder()
                .loyaltyPoints(800)
                .membershipLevel("SILVER")
                .build();
        cp.setId("cp-1");

        User customer = User.builder()
                .username("cust01")
                .phone("0901234567")
                .customerProfile(cp)
                .build();
        customer.setId("user-cust-1");

        Product productA = Product.builder()
                .productCode("PROD-A")
                .name("Trà Sữa Matcha")
                .price(BigDecimal.valueOf(50000))
                .stock(5)
                .productType(ProductType.READY_TO_SELL)
                .build();
        productA.setId("prod-a");

        Product productB = Product.builder()
                .productCode("PROD-B")
                .name("Bánh Croissant")
                .price(BigDecimal.valueOf(50000))
                .stock(5)
                .productType(ProductType.READY_TO_SELL)
                .build();
        productB.setId("prod-b");

        Orders order = Orders.builder()
                .orderCode("ORD-PRORATE-01")
                .status(OrderStatus.PAID)
                .totalPrice(BigDecimal.valueOf(100000))
                .discountAmount(BigDecimal.valueOf(20000))
                .finalAmount(BigDecimal.valueOf(80000))
                .build();
        order.setId("order-prorate-1");

        OrderDetail detailA = OrderDetail.builder()
                .order(order)
                .product(productA)
                .price(BigDecimal.valueOf(50000))
                .quantity(1)
                .refundedQuantity(0)
                .totalPrice(BigDecimal.valueOf(50000))
                .build();
        OrderDetail detailB = OrderDetail.builder()
                .order(order)
                .product(productB)
                .price(BigDecimal.valueOf(50000))
                .quantity(1)
                .refundedQuantity(0)
                .totalPrice(BigDecimal.valueOf(50000))
                .build();
        order.setOrderDetails(new java.util.LinkedHashSet<>(List.of(detailA, detailB)));

        Payment paidPayment = Payment.builder()
                .order(order)
                .user(customer)
                .amount(BigDecimal.valueOf(80000))
                .totalRefunded(BigDecimal.ZERO)
                .earnedPoints(800)
                .status(PaymentStatus.SUCCESS)
                .method(PaymentMethod.CASH)
                .build();
        paidPayment.setId("pay-prorate-1");

        com.possystem.backend.payment.dto.RefundItemRequest itemReq = new com.possystem.backend.payment.dto.RefundItemRequest();
        itemReq.setProductId("prod-a");
        itemReq.setQuantity(1);
        com.possystem.backend.payment.dto.RefundRequest refundRequest = com.possystem.backend.payment.dto.RefundRequest.builder()
                .items(List.of(itemReq))
                .reason("Khách đổi món")
                .build();

        when(paymentRepository.findById("pay-prorate-1")).thenReturn(Optional.of(paidPayment));
        when(productRepository.findByIdWithLock("prod-a")).thenReturn(Optional.of(productA));
        when(customerProfileRepository.findByIdWithLock("cp-1")).thenReturn(Optional.of(cp));
        when(loyaltyTransactionRepository.findByCustomerProfile_IdOrderByCreatedAtDesc(eq("cp-1"), any()))
                .thenReturn(org.springframework.data.domain.Page.empty());
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(paymentMapper.toPaymentResponse(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            return PaymentResponse.builder()
                    .id(p.getId())
                    .amount(p.getAmount())
                    .status(p.getStatus())
                    .build();
        });

        PaymentResponse response = paymentService.refundItems("pay-prorate-1", refundRequest);

        assertNotNull(response);
        assertEquals(PaymentStatus.PARTIALLY_REFUNDED, paidPayment.getStatus());
        assertEquals(0, BigDecimal.valueOf(40000).compareTo(paidPayment.getTotalRefunded()),
                "Hoàn 50,000 trên tổng gross 100,000 sau giảm giá chỉ hoàn net 40,000");
        assertEquals(6, productA.getStock(), "Stock sản phẩm được hoàn tăng thêm 1");
        assertEquals(400, cp.getLoyaltyPoints(), "Thu hồi 50% điểm đã tích (400 điểm)");
        verify(loyaltyTransactionRepository, times(1)).save(argThat((LoyaltyTransaction tx) ->
                "REFUND".equals(tx.getTransactionType())
                        && tx.getPointsChange() == -400
                        && tx.getBalanceAfter() == 400
        ));
    }

    @Test
    @DisplayName("Security Test (Thermal Receipt XSS): Escape HTML cho tên khách, món và ghi chú")
    void thermalReceipt_EscapesHtmlInputsToPreventXss() {
        PaymentResponse payment = PaymentResponse.builder()
                .amount(BigDecimal.valueOf(35000))
                .method(PaymentMethod.CASH)
                .paymentDate(LocalDateTime.of(2026, 12, 7, 20, 0))
                .transactionId("TXN-XSS-01")
                .cashReceived(BigDecimal.valueOf(50000))
                .changeAmount(BigDecimal.valueOf(15000))
                .fullName("<script>alert(1)</script>")
                .build();
        com.possystem.backend.order.dto.OrderDetailResponse detail = com.possystem.backend.order.dto.OrderDetailResponse.builder()
                .name("<img src=x onerror=alert(2)>")
                .note("<b>Ít đường</b>")
                .price(BigDecimal.valueOf(35000))
                .quantity(1)
                .build();
        com.possystem.backend.order.dto.OrderResponse orderRes = com.possystem.backend.order.dto.OrderResponse.builder()
                .orderCode("ORD-XSS-01")
                .totalPrice(BigDecimal.valueOf(35000))
                .finalAmount(BigDecimal.valueOf(35000))
                .discountAmount(BigDecimal.ZERO)
                .orderDetails(List.of(detail))
                .build();

        String html = ThermalReceiptRenderer.render(payment, orderRes, "<staff>");

        assertFalse(html.contains("<script>"));
        assertFalse(html.contains("<img src=x onerror=alert(2)>"));
        assertFalse(html.contains("<b>Ít đường</b>"));
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
        assertTrue(html.contains("&lt;b&gt;Ít đường&lt;/b&gt;"));
    }
}
