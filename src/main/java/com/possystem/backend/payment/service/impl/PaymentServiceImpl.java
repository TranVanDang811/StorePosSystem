package com.possystem.backend.payment.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.*;
import com.lowagie.text.Font;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.possystem.backend.common.cache.CacheInvalidationService;
import com.possystem.backend.common.enums.OrderStatus;
import com.possystem.backend.common.enums.PaymentMethod;
import com.possystem.backend.common.enums.PaymentStatus;
import com.possystem.backend.common.enums.ProductStatus;
import com.possystem.backend.common.enums.ProductType;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.common.observability.PosBusinessMetrics;
import com.possystem.backend.common.outbox.event.PosEventType;
import com.possystem.backend.common.outbox.service.OutboxPublisher;
import com.possystem.backend.common.util.CurrencyUtils;
import com.possystem.backend.common.util.mapper.OrderMapper;
import com.possystem.backend.common.util.mapper.PaymentMapper;
import com.possystem.backend.discount.dto.PointDiscountResult;
import com.possystem.backend.discount.service.DiscountService;
import com.possystem.backend.order.dto.OrderResponse;
import com.possystem.backend.order.dto.OrderDetailResponse;
import com.possystem.backend.order.entity.OrderDetail;
import com.possystem.backend.order.entity.Orders;
import com.possystem.backend.order.repository.OrderRepository;
import com.possystem.backend.payment.dto.*;
import com.possystem.backend.payment.entity.Payment;
import com.possystem.backend.payment.entity.PaymentRefund;
import com.possystem.backend.payment.repository.PaymentRefundRepository;
import com.possystem.backend.payment.repository.PaymentRepository;
import com.possystem.backend.payment.service.PaymentService;
import com.possystem.backend.payment.util.ThermalReceiptRenderer;
import com.possystem.backend.product.entity.Product;
import com.possystem.backend.product.entity.ProductRecipe;
import com.possystem.backend.common.enums.ShiftStatus;
import com.possystem.backend.product.repository.ProductRecipeRepository;
import com.possystem.backend.product.repository.ProductRepository;
import com.possystem.backend.shift.repository.ShiftRepository;
import com.possystem.backend.shift.service.PosTerminalSessionService;
import com.possystem.backend.role.entity.Role;
import com.possystem.backend.role.repository.RoleRepository;
import com.possystem.backend.user.dto.CustomerHistoryResponse;
import com.possystem.backend.user.dto.LoyaltyAdjustmentRequest;
import com.possystem.backend.user.dto.LoyaltyTransactionResponse;
import com.possystem.backend.user.entity.CustomerProfile;
import com.possystem.backend.user.entity.User;
import com.possystem.backend.user.repository.CustomerProfileRepository;
import com.possystem.backend.user.repository.UserRepository;
import com.possystem.backend.user.util.UserLookupHelper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.awt.*;
import java.io.ByteArrayOutputStream;
import com.possystem.backend.product.entity.StockMovement;
import com.possystem.backend.product.repository.StockMovementRepository;
import com.possystem.backend.user.entity.LoyaltyTransaction;
import com.possystem.backend.user.repository.LoyaltyTransactionRepository;
import java.util.stream.Collectors;
import java.util.Map;
import java.util.Set;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class PaymentServiceImpl implements PaymentService {
    private static final int MAX_SELF_LOYALTY_ORDERS_PER_DAY = 2;
    private static final int MAX_LOYALTY_ORDERS_PER_PHONE_PER_DAY = 4;

    PaymentRepository paymentRepository;
    OrderRepository orderRepository;
    PaymentMapper paymentMapper;
    OrderMapper orderMapper;
    final UserRepository userRepository;
    CustomerProfileRepository customerProfileRepository;
    final ObjectMapper objectMapper;
    final DiscountService discountService;
    ProductRepository productRepository;
    ShiftRepository shiftRepository;
    OutboxPublisher outboxPublisher;
    StockMovementRepository stockMovementRepository;
    LoyaltyTransactionRepository loyaltyTransactionRepository;
    CacheInvalidationService cacheInvalidationService;
    PosBusinessMetrics businessMetrics;
    PosTerminalSessionService posTerminalSessionService;
    @lombok.experimental.NonFinal
    @Autowired(required = false)
    RoleRepository roleRepository;
    @lombok.experimental.NonFinal
    @Autowired(required = false)
    ProductRecipeRepository productRecipeRepository;
    @lombok.experimental.NonFinal
    @Autowired(required = false)
    PaymentRefundRepository paymentRefundRepository;

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    @Transactional
    public PaymentResponse createPayment(PaymentRequest request) {

        // =========================
        // 0. SHIFT GUARD: Bắt buộc phải có ca làm việc đang mở (Hỗ trợ đa quầy)
        // =========================
        String effectiveTerminalId = (request.getTerminalId() != null && !request.getTerminalId().isBlank())
                ? request.getTerminalId().trim().toUpperCase(java.util.Locale.ROOT)
                : "POS_1";
        boolean hasOpenShift = (request.getTerminalId() != null && !request.getTerminalId().isBlank())
                ? shiftRepository.existsByStatusAndTerminalId(ShiftStatus.OPEN, effectiveTerminalId)
                : shiftRepository.existsByStatus(ShiftStatus.OPEN);
        if (!hasOpenShift) {
            throw new AppException(ErrorCode.NO_OPENED_SHIFT);
        }

        // 0.1 IDEMPOTENCY KEY CHECK: Chống xử lý trùng lặp request
        String normalizedIdempotencyKey = (request.getIdempotencyKey() != null
                && !request.getIdempotencyKey().isBlank())
                        ? request.getIdempotencyKey().trim()
                        : null;
        if (normalizedIdempotencyKey != null) {
            var existingIdempotent = paymentRepository.findByIdempotencyKey(normalizedIdempotencyKey);
            if (existingIdempotent.isPresent()) {
                Payment p = existingIdempotent.get();
                if (p.getOrder() == null || !p.getOrder().getId().equals(request.getOrderId())) {
                    throw new AppException(ErrorCode.INVALID_REQUEST,
                            "Idempotency key đã được sử dụng cho một đơn hàng khác");
                }
                log.warn("Idempotent payment detected for key {}. Returning existing record {}.",
                        normalizedIdempotencyKey, p.getId());
                PaymentResponse replay = paymentMapper.toPaymentResponse(p);
                replay.setEarnedPoints(p.getEarnedPoints() != null ? p.getEarnedPoints() : 0);
                replay.setUsedPoints(p.getUsedPoints() != null ? p.getUsedPoints() : 0);
                return replay;
            }
        }

        Orders order = orderRepository.findByIdWithLock(request.getOrderId())
                .or(() -> orderRepository.findById(request.getOrderId()))
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_FOUND));

        if (order.getStatus() == OrderStatus.CANCELED) {
            throw new AppException(ErrorCode.CANNOT_CANCEL_ORDER, "Không thể thanh toán đơn hàng đã bị hủy");
        }

        Payment existingPayment = paymentRepository.findByOrder_Id(order.getId());
        if (existingPayment != null) {
            // Idempotent replay: Nếu đơn hàng đã hoàn tất thanh toán thành công từ trước,
            // trả về PaymentResponse hiện có
            if (order.getStatus() == OrderStatus.PAID && existingPayment.getStatus() == PaymentStatus.SUCCESS) {
                log.warn(
                        "Idempotent replay detected for orderId {}. Returning existing payment response without re-processing.",
                        order.getId());
                PaymentResponse replay = paymentMapper.toPaymentResponse(existingPayment);
                replay.setEarnedPoints(
                        existingPayment.getEarnedPoints() != null ? existingPayment.getEarnedPoints() : 0);
                replay.setUsedPoints(existingPayment.getUsedPoints() != null ? existingPayment.getUsedPoints() : 0);
                return replay;
            }
            throw new AppException(ErrorCode.PAYMENT_ALREADY_EXISTS);
        }

        User user = null;
        CustomerProfile profile = null;
        CustomerProfile lockedProfile = null;
        if (request.getUserPhone() != null && !request.getUserPhone().isBlank()) {
            user = UserLookupHelper.findBestByPhone(userRepository, request.getUserPhone())
                    .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

            Authentication preCheckAuth = SecurityContextHolder.getContext().getAuthentication();
            String cashierName = (preCheckAuth != null && preCheckAuth.isAuthenticated()
                    && preCheckAuth.getName() != null)
                            ? preCheckAuth.getName()
                            : null;

            profile = ensureCustomerProfileForUser(user);
            if (profile != null) {
                lockedProfile = profile.getId() != null
                        ? customerProfileRepository.findByIdWithLock(profile.getId()).orElse(profile)
                        : profile;
            }
            assertLoyaltyFrequencyWithinLimits(order, user, cashierName);
        }

        try {
            BigDecimal orderFinalAmount = order.getFinalAmount();

            boolean hasFullDiscount = order.getTotalPrice() != null
                    && order.getTotalPrice().compareTo(BigDecimal.ZERO) > 0
                    && order.getDiscountAmount() != null
                    && order.getDiscountAmount().compareTo(order.getTotalPrice()) >= 0;
            if (orderFinalAmount == null || orderFinalAmount.compareTo(BigDecimal.ZERO) < 0
                    || (orderFinalAmount.compareTo(BigDecimal.ZERO) == 0 && !hasFullDiscount)) {
                throw new AppException(ErrorCode.INVALID_ORDER_AMOUNT);
            }

            // 1. Deterministic Pessimistic Locking on products (sorted IDs prevent
            // cross-order deadlocks)
            Set<String> productIds = order.getOrderDetails().stream()
                    .map(detail -> detail.getProduct().getId())
                    .collect(Collectors.toCollection(java.util.TreeSet::new));
            List<String> sortedProductIds = new ArrayList<>(productIds);

            Map<String, Product> lockedProductMap = productRepository.findAllByIdWithLock(sortedProductIds).stream()
                    .collect(Collectors.toMap(Product::getId, p -> p));

            Map<String, List<ProductRecipe>> recipesByProductId = new java.util.HashMap<>();
            if (productRecipeRepository != null && !productIds.isEmpty()) {
                List<ProductRecipe> foundRecipes = productRecipeRepository.findByProduct_IdIn(productIds);
                if (foundRecipes != null) {
                    for (ProductRecipe r : foundRecipes) {
                        if (r.getProduct() != null && r.getProduct().getId() != null) {
                            recipesByProductId
                                    .computeIfAbsent(r.getProduct().getId(), k -> new ArrayList<>())
                                    .add(r);
                        }
                    }
                }
            }

            Map<String, BigDecimal> ingredientRequiredQtyMap = new java.util.LinkedHashMap<>();

            // Validate stock availability under lock (direct items vs recipe ingredients)
            for (OrderDetail detail : order.getOrderDetails()) {
                Product product = lockedProductMap.getOrDefault(detail.getProduct().getId(), detail.getProduct());
                if (product == null) {
                    throw new AppException(ErrorCode.PRODUCT_OUT_OF_STOCK, "Sản phẩm không tồn tại");
                }
                List<ProductRecipe> recipes = recipesByProductId.getOrDefault(product.getId(), List.of());
                if (product.getProductType() == ProductType.PREPARED && !recipes.isEmpty()) {
                    for (ProductRecipe r : recipes) {
                        if (r.getIngredient() == null || r.getIngredient().getId() == null) {
                            continue;
                        }
                        BigDecimal needed = r.getQuantityRequired()
                                .multiply(BigDecimal.valueOf(detail.getQuantity()));
                        ingredientRequiredQtyMap.merge(r.getIngredient().getId(), needed, BigDecimal::add);
                    }
                } else if (product.getStock() < detail.getQuantity()) {
                    throw new AppException(ErrorCode.PRODUCT_OUT_OF_STOCK,
                            "Sản phẩm " + product.getName() + " đã hết hoặc không đủ tồn kho");
                }
            }

            Map<String, Product> lockedIngredientMap = new java.util.HashMap<>();
            if (!ingredientRequiredQtyMap.isEmpty()) {
                List<String> sortedIngIds = new ArrayList<>(new java.util.TreeSet<>(ingredientRequiredQtyMap.keySet()));
                productRepository.findAllByIdWithLock(sortedIngIds)
                        .forEach(ing -> lockedIngredientMap.put(ing.getId(), ing));
                for (Map.Entry<String, BigDecimal> entry : ingredientRequiredQtyMap.entrySet()) {
                    Product ing = lockedIngredientMap.get(entry.getKey());
                    if (ing == null || ing.getAvailableRecipeQuantity().compareTo(entry.getValue()) < 0) {
                        throw new AppException(ErrorCode.PRODUCT_OUT_OF_STOCK,
                                "Nguyên liệu '" + (ing != null ? ing.getName() : entry.getKey())
                                        + "' không đủ để pha chế đơn hàng!");
                    }
                }
            }

            // =========================

            int actualUsedPoints = 0;
            BigDecimal pointDiscount = BigDecimal.ZERO;

            if (lockedProfile != null && request.getUsedPoints() != null && request.getUsedPoints() > 0) {

                PointDiscountResult result = discountService.applyPointDiscount(
                        lockedProfile,
                        request.getUsedPoints(),
                        orderFinalAmount);

                pointDiscount = result.getDiscountAmount();
                actualUsedPoints = result.getUsedPoints();

                // Lưu lịch sử dùng điểm chống trùng
                LoyaltyTransaction redeemTx = LoyaltyTransaction.builder()
                        .customerProfile(lockedProfile)
                        .referenceId(order.getId())
                        .transactionType("REDEEM")
                        .pointsChange(-actualUsedPoints)
                        .balanceAfter(lockedProfile.getLoyaltyPoints())
                        .idempotencyKey("REDEEM-" + order.getId())
                        .note("Trừ điểm tích lũy đơn " + order.getOrderCode())
                        .build();
                loyaltyTransactionRepository.save(redeemTx);
            }

            // =========================

            BigDecimal paymentAmount = orderFinalAmount.subtract(pointDiscount);

            if (paymentAmount.compareTo(BigDecimal.ZERO) < 0) {
                paymentAmount = BigDecimal.ZERO;
            }

            // =========================

            if (request.getMethod() == PaymentMethod.CASH) {

                if (request.getCashReceived() == null ||
                        request.getCashReceived().compareTo(paymentAmount) < 0) {

                    throw new AppException(ErrorCode.INVALID_PAYMENT_AMOUNT,
                            "Khách đưa không đủ tiền");
                }
            }

            // =========================

            BigDecimal changeAmount = BigDecimal.ZERO;

            if (request.getMethod() == PaymentMethod.CASH) {
                changeAmount = request.getCashReceived().subtract(paymentAmount);
            }

            // =========================

            int earnedPoints = 0;
            int remainingPoints = 0;

            if (lockedProfile != null && paymentAmount.compareTo(BigDecimal.ZERO) > 0) {

                earnedPoints = paymentAmount
                        .multiply(BigDecimal.valueOf(0.01))
                        .setScale(0, RoundingMode.DOWN)
                        .intValue();

                if (earnedPoints > 0) {
                    lockedProfile.setLoyaltyPoints(lockedProfile.getLoyaltyPoints() + earnedPoints);
                    lockedProfile
                            .setMembershipLevel(resolveMembershipTierAfterAdjustment(lockedProfile.getLoyaltyPoints()));
                    customerProfileRepository.save(lockedProfile);

                    LoyaltyTransaction earnTx = LoyaltyTransaction.builder()
                            .customerProfile(lockedProfile)
                            .referenceId(order.getId())
                            .transactionType("EARN")
                            .pointsChange(earnedPoints)
                            .balanceAfter(lockedProfile.getLoyaltyPoints())
                            .idempotencyKey("EARN-" + order.getId())
                            .note("Tích điểm 1% đơn " + order.getOrderCode())
                            .build();
                    loyaltyTransactionRepository.save(earnTx);
                }

                remainingPoints = lockedProfile.getLoyaltyPoints();
            }

            // =========================

            if (posTerminalSessionService != null) {
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                if (auth != null && auth.isAuthenticated() && auth.getName() != null) {
                    posTerminalSessionService.assertUsernameCanOperateTerminal(auth.getName(), effectiveTerminalId);
                }
            }

            Payment payment = Payment.builder()
                    .order(order)
                    .user(user)
                    .amount(paymentAmount)
                    .pointDiscount(pointDiscount)
                    .cashReceived(request.getCashReceived())
                    .changeAmount(changeAmount)
                    .method(request.getMethod())
                    .status(PaymentStatus.SUCCESS)
                    .paymentDate(LocalDateTime.now())
                    .transactionId(generateTransactionId())
                    .idempotencyKey(normalizedIdempotencyKey)
                    .terminalId(effectiveTerminalId)
                    .note(request.getNote())
                    .earnedPoints(earnedPoints)
                    .usedPoints(actualUsedPoints)
                    .build();

            payment = paymentRepository.save(payment);

            // =========================
            // Deduct inventory under lock, record StockMovement, and collect
            // InventoryUpdated payloads
            List<Map<String, Object>> stockEvents = new ArrayList<>();
            for (OrderDetail detail : order.getOrderDetails()) {
                Product product = lockedProductMap.getOrDefault(detail.getProduct().getId(), detail.getProduct());
                List<ProductRecipe> recipes = recipesByProductId.getOrDefault(product.getId(), List.of());
                if (product.getProductType() == ProductType.PREPARED && !recipes.isEmpty()) {
                    // Món chế biến trừ kho theo nguyên liệu phía dưới
                    continue;
                }
                int beforeStock = product.getStock();
                product.deductStock(detail.getQuantity());
                productRepository.save(product);

                StockMovement movement = StockMovement.builder()
                        .product(product)
                        .movementType("SALE")
                        .referenceId(order.getId())
                        .quantityBefore(beforeStock)
                        .quantityChange(-detail.getQuantity())
                        .quantityAfter(product.getStock())
                        .note("Bán hàng POS - Đơn " + order.getOrderCode())
                        .createdBy(user != null ? user.getId() : null)
                        .build();
                stockMovementRepository.save(movement);

                Map<String, Object> invPayload = new java.util.LinkedHashMap<>();
                invPayload.put("productId", product.getId());
                invPayload.put("productCode", product.getProductCode());
                invPayload.put("productName", product.getName());
                invPayload.put("movementType", "SALE");
                invPayload.put("beforeStock", beforeStock);
                invPayload.put("quantityChange", -detail.getQuantity());
                invPayload.put("afterStock", product.getStock());
                invPayload.put("referenceId", order.getId());
                stockEvents.add(invPayload);
            }

            if (!ingredientRequiredQtyMap.isEmpty()) {
                for (Map.Entry<String, BigDecimal> entry : ingredientRequiredQtyMap.entrySet()) {
                    Product ing = lockedIngredientMap.get(entry.getKey());
                    if (ing == null)
                        continue;
                    int beforeStock = ing.getStock();
                    int wholeUnitsDeducted = ing.deductIngredientRecipeQuantity(entry.getValue());
                    productRepository.save(ing);

                    if (wholeUnitsDeducted > 0) {
                        StockMovement movement = StockMovement.builder()
                                .product(ing)
                                .movementType("RECIPE_SALE")
                                .referenceId(order.getId())
                                .quantityBefore(beforeStock)
                                .quantityChange(-wholeUnitsDeducted)
                                .quantityAfter(ing.getStock())
                                .note("Tiêu hao nguyên liệu pha chế - Đơn " + order.getOrderCode())
                                .createdBy(user != null ? user.getId() : null)
                                .build();
                        stockMovementRepository.save(movement);

                        Map<String, Object> invPayload = new java.util.LinkedHashMap<>();
                        invPayload.put("productId", ing.getId());
                        invPayload.put("productCode", ing.getProductCode());
                        invPayload.put("productName", ing.getName());
                        invPayload.put("movementType", "RECIPE_SALE");
                        invPayload.put("beforeStock", beforeStock);
                        invPayload.put("quantityChange", -wholeUnitsDeducted);
                        invPayload.put("afterStock", ing.getStock());
                        invPayload.put("referenceId", order.getId());
                        stockEvents.add(invPayload);
                    }
                }
            }
            order.setStatus(OrderStatus.PAID);
            order.setTerminalId(effectiveTerminalId);
            orderRepository.save(order);

            // Finalize voucher / discount usage on successful payment
            if (discountService != null && order.getDiscountCode() != null && !order.getDiscountCode().isBlank()) {
                discountService.finalizeDiscountUsage(order, user);
            }

            // =========================

            PaymentResponse response = paymentMapper.toPaymentResponse(payment);

            response.setEarnedPoints(earnedPoints);
            response.setRemainingPoints(remainingPoints);
            response.setUsedPoints(actualUsedPoints);

            Authentication currentAuth = SecurityContextHolder.getContext().getAuthentication();
            String cashierUsername = (currentAuth != null && currentAuth.isAuthenticated()
                    && currentAuth.getName() != null)
                            ? currentAuth.getName()
                            : null;
            String actorName = cashierUsername != null ? cashierUsername : "Guest";

            if (orderMapper != null) {
                OrderResponse orderRes = orderMapper.toResponse(order);
                if (orderRes != null) {
                    response.setInvoiceHtml(ThermalReceiptRenderer.render(response, orderRes, actorName));
                }
            }

            // Transactional Outbox: Emit PaymentCompleted, OrderCompleted,
            // InventoryUpdated, LoyaltyPointsEarned atomically
            if (outboxPublisher != null) {
                Map<String, Object> paymentPayload = new java.util.LinkedHashMap<>();
                paymentPayload.put("paymentId", payment.getId());
                paymentPayload.put("orderId", order.getId());
                paymentPayload.put("orderCode", order.getOrderCode());
                paymentPayload.put("amount", payment.getAmount());
                paymentPayload.put("finalAmount", response.getFinalAmount());
                paymentPayload.put("method", payment.getMethod() != null ? payment.getMethod().name() : null);
                paymentPayload.put("transactionId", payment.getTransactionId());
                if (cashierUsername != null) {
                    paymentPayload.put("actor", cashierUsername);
                }
                paymentPayload.put("userId", user != null ? user.getId() : null);
                paymentPayload.put("userPhone", user != null ? user.getPhone() : null);
                paymentPayload.put("earnedPoints", earnedPoints);
                paymentPayload.put("usedPoints", actualUsedPoints);
                outboxPublisher.publishInCurrentTransaction(
                        "PAYMENT",
                        payment.getId(),
                        PosEventType.PAYMENT_COMPLETED,
                        "order:" + order.getId(),
                        order.getOrderCode(),
                        paymentPayload);

                Map<String, Object> orderCompletedPayload = new java.util.LinkedHashMap<>();
                orderCompletedPayload.put("orderId", order.getId());
                orderCompletedPayload.put("orderCode", order.getOrderCode());
                orderCompletedPayload.put("paymentId", payment.getId());
                orderCompletedPayload.put("amount", payment.getAmount());
                orderCompletedPayload.put("status", OrderStatus.PAID.name());
                outboxPublisher.publishInCurrentTransaction(
                        "ORDER",
                        order.getId(),
                        PosEventType.ORDER_COMPLETED,
                        "order:" + order.getId(),
                        order.getOrderCode(),
                        orderCompletedPayload);

                for (Map<String, Object> invPayload : stockEvents) {
                    String pid = String.valueOf(invPayload.get("productId"));
                    outboxPublisher.publishInCurrentTransaction(
                            "INVENTORY",
                            pid,
                            PosEventType.INVENTORY_UPDATED,
                            "product:" + pid,
                            order.getOrderCode(),
                            invPayload);
                }

                if (earnedPoints > 0 && lockedProfile != null) {
                    Map<String, Object> loyaltyPayload = new java.util.LinkedHashMap<>();
                    loyaltyPayload.put("customerProfileId", lockedProfile.getId());
                    loyaltyPayload.put("userId", user != null ? user.getId() : null);
                    loyaltyPayload.put("userPhone", user != null ? user.getPhone() : null);
                    loyaltyPayload.put("orderId", order.getId());
                    loyaltyPayload.put("orderCode", order.getOrderCode());
                    loyaltyPayload.put("pointsEarned", earnedPoints);
                    loyaltyPayload.put("balanceAfter", remainingPoints);
                    outboxPublisher.publishInCurrentTransaction(
                            "LOYALTY",
                            lockedProfile.getId(),
                            PosEventType.LOYALTY_POINTS_EARNED,
                            "customer:" + lockedProfile.getId(),
                            order.getOrderCode(),
                            loyaltyPayload);
                }

                boolean isSelfLoyaltyPurchase = user != null
                        && cashierUsername != null
                        && user.getUsername() != null
                        && cashierUsername.equalsIgnoreCase(user.getUsername());
                if (isSelfLoyaltyPurchase) {
                    Map<String, Object> selfLoyaltyPayload = new java.util.LinkedHashMap<>();
                    selfLoyaltyPayload.put("actor", cashierUsername);
                    selfLoyaltyPayload.put("cashier", cashierUsername);
                    selfLoyaltyPayload.put("userId", user.getId());
                    selfLoyaltyPayload.put("userPhone", user.getPhone());
                    selfLoyaltyPayload.put("customerName", user.getFullName());
                    selfLoyaltyPayload.put("orderId", order.getId());
                    selfLoyaltyPayload.put("orderCode", order.getOrderCode());
                    selfLoyaltyPayload.put("paymentId", payment.getId());
                    selfLoyaltyPayload.put("pointsEarned", earnedPoints);
                    selfLoyaltyPayload.put("usedPoints", actualUsedPoints);
                    selfLoyaltyPayload.put("balanceAfter", remainingPoints);
                    outboxPublisher.publishInCurrentTransaction(
                            "LOYALTY",
                            lockedProfile != null ? lockedProfile.getId() : user.getId(),
                            PosEventType.SELF_LOYALTY_PURCHASE,
                            "user:" + user.getId(),
                            order.getOrderCode(),
                            selfLoyaltyPayload);
                }
            }

            if (cacheInvalidationService != null) {
                cacheInvalidationService.evictAfterSaleOrRefund();
            }

            if (businessMetrics != null) {
                businessMetrics.recordPaymentCompleted(payment.getMethod(), payment.getAmount(), "POS");
                for (Map<String, Object> invPayload : stockEvents) {
                    Object deltaObj = invPayload.get("quantityChange");
                    if (deltaObj instanceof Number n) {
                        businessMetrics.recordInventoryAdjustment("SALE", n.intValue());
                    }
                }
            }

            return response;
        } catch (RuntimeException ex) {
            if (businessMetrics != null) {
                businessMetrics.recordPaymentFailed(request.getMethod(), ex.getMessage(), "POS");
            }
            publishPaymentFailedSafely(order, request.getMethod(), ex.getMessage());
            throw ex;
        }
    }

    private void assertLoyaltyFrequencyWithinLimits(Orders order, User user, String cashierUsername) {
        if (user == null || user.getId() == null) {
            return;
        }
        LocalDate today = LocalDate.now();
        LocalDateTime startOfDay = today.atStartOfDay();
        LocalDateTime endOfDay = today.atTime(23, 59, 59, 999999999);

        long todayLoyaltyOrders = paymentRepository.countByUser_IdAndStatusAndPaymentDateBetween(
                user.getId(), PaymentStatus.SUCCESS, startOfDay, endOfDay);

        boolean isSelfLoyaltyPurchase = cashierUsername != null
                && user.getUsername() != null
                && cashierUsername.equalsIgnoreCase(user.getUsername());

        if (isSelfLoyaltyPurchase && todayLoyaltyOrders >= MAX_SELF_LOYALTY_ORDERS_PER_DAY) {
            publishLoyaltyFraudSuspectedSafely(
                    order, user, cashierUsername, "SELF_LOYALTY_DAILY_LIMIT",
                    todayLoyaltyOrders + 1, MAX_SELF_LOYALTY_ORDERS_PER_DAY);
            throw new AppException(ErrorCode.SELF_LOYALTY_DAILY_LIMIT_EXCEEDED);
        }

        if (todayLoyaltyOrders >= MAX_LOYALTY_ORDERS_PER_PHONE_PER_DAY) {
            publishLoyaltyFraudSuspectedSafely(
                    order, user, cashierUsername, "PHONE_VELOCITY_LIMIT",
                    todayLoyaltyOrders + 1, MAX_LOYALTY_ORDERS_PER_PHONE_PER_DAY);
            throw new AppException(ErrorCode.LOYALTY_DAILY_LIMIT_EXCEEDED);
        }
    }

    private void publishLoyaltyFraudSuspectedSafely(
            Orders order,
            User user,
            String cashierUsername,
            String ruleCode,
            long attemptCount,
            int limit) {
        if (outboxPublisher == null || order == null || user == null) {
            return;
        }
        Map<String, Object> fraudPayload = new java.util.LinkedHashMap<>();
        fraudPayload.put("actor", cashierUsername != null ? cashierUsername : "SYSTEM");
        fraudPayload.put("cashier", cashierUsername != null ? cashierUsername : "SYSTEM");
        fraudPayload.put("ruleCode", ruleCode);
        fraudPayload.put("attemptCount", attemptCount);
        fraudPayload.put("limit", limit);
        fraudPayload.put("userId", user.getId());
        fraudPayload.put("userPhone", user.getPhone());
        fraudPayload.put("customerName", user.getFullName());
        fraudPayload.put("orderId", order.getId());
        fraudPayload.put("orderCode", order.getOrderCode());

        Runnable dispatch = () -> outboxPublisher.publishFailureInNewTransaction(
                "LOYALTY",
                user.getId(),
                PosEventType.LOYALTY_FRAUD_SUSPECTED,
                "user:" + user.getId(),
                order.getOrderCode(),
                fraudPayload);
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCompletion(int status) {
                            try {
                                dispatch.run();
                            } catch (Exception loggingEx) {
                                log.warn("Could not record LoyaltyFraudSuspected event for order {}: {}", order.getId(),
                                        loggingEx.getMessage());
                            }
                        }
                    });
        } else {
            try {
                dispatch.run();
            } catch (Exception loggingEx) {
                log.warn("Could not record LoyaltyFraudSuspected event for order {}: {}", order.getId(),
                        loggingEx.getMessage());
            }
        }
    }

    private void publishPaymentFailedSafely(Orders order, PaymentMethod method, String reason) {
        if (outboxPublisher == null || order == null) {
            return;
        }
        Map<String, Object> failPayload = new java.util.LinkedHashMap<>();
        failPayload.put("orderId", order.getId());
        failPayload.put("orderCode", order.getOrderCode());
        failPayload.put("method", method != null ? method.name() : null);
        failPayload.put("reason", reason != null ? reason : "Payment processing failed");

        Runnable dispatch = () -> outboxPublisher.publishFailureInNewTransaction(
                "PAYMENT",
                order.getId(),
                PosEventType.PAYMENT_FAILED,
                "order:" + order.getId(),
                order.getOrderCode(),
                failPayload);
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCompletion(int status) {
                            try {
                                dispatch.run();
                            } catch (Exception loggingEx) {
                                log.warn("Could not record PaymentFailed outbox event for order {}: {}", order.getId(),
                                        loggingEx.getMessage());
                            }
                        }
                    });
        } else {
            try {
                dispatch.run();
            } catch (Exception loggingEx) {
                log.warn("Could not record PaymentFailed outbox event for order {}: {}", order.getId(),
                        loggingEx.getMessage());
            }
        }
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public PaymentResponse getByOrderId(String orderId) {
        Payment payment = paymentRepository.findByOrder_Id(orderId);
        if (payment == null) {
            throw new AppException(ErrorCode.PAYMENT_NOT_FOUND);
        }
        return paymentMapper.toPaymentResponse(payment);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public PaymentResponse getPaymentById(String paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_NOT_FOUND));

        return paymentMapper.toPaymentResponse(payment);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    public Page<PaymentResponse> getPayments(
            int page,
            int size,
            String fromDate,
            String toDate,
            String status,
            String method,
            String keyword) {
        return getPayments(page, size, fromDate, toDate, status, method, keyword, null);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    public Page<PaymentResponse> getPayments(
            int page,
            int size,
            String fromDate,
            String toDate,
            String status,
            String method,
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

        PaymentStatus paymentStatus = null;
        if (status != null && !status.isBlank()) {
            paymentStatus = PaymentStatus.valueOf(status);
        }

        PaymentMethod paymentMethod = null;
        if (method != null && !method.isBlank()) {
            paymentMethod = PaymentMethod.valueOf(method);
        }

        String normalizedTerminal = normalizeTerminalFilter(terminalId);
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, size));

        return paymentRepository.filterPayments(
                from,
                to,
                paymentStatus,
                paymentMethod,
                keyword,
                normalizedTerminal,
                pageable).map(paymentMapper::toPaymentResponse);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    public PaymentSummaryResponse getPaymentSummary(
            String fromDate,
            String toDate,
            String status,
            String method,
            String keyword) {
        return getPaymentSummary(fromDate, toDate, status, method, keyword, null);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    public PaymentSummaryResponse getPaymentSummary(
            String fromDate,
            String toDate,
            String status,
            String method,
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

        PaymentStatus paymentStatus = null;
        if (status != null && !status.isBlank()) {
            paymentStatus = PaymentStatus.valueOf(status);
        }

        PaymentMethod paymentMethod = null;
        if (method != null && !method.isBlank()) {
            paymentMethod = PaymentMethod.valueOf(method);
        }

        String normalizedTerminal = normalizeTerminalFilter(terminalId);
        Object statsObj = paymentRepository.getPaymentSummaryStats(
                from,
                to,
                paymentStatus,
                paymentMethod,
                keyword,
                normalizedTerminal);

        Object[] row = null;
        if (statsObj instanceof Object[]) {
            row = (Object[]) statsObj;
        } else if (statsObj instanceof List<?> list && !list.isEmpty()) {
            Object first = list.get(0);
            if (first instanceof Object[]) {
                row = (Object[]) first;
            }
        }

        if (row != null && row.length >= 5) {
            return PaymentSummaryResponse.builder()
                    .totalTransactions(row[0] != null ? ((Number) row[0]).longValue() : 0L)
                    .totalRevenue(CurrencyUtils.toBigDecimal(row[1]))
                    .totalCash(CurrencyUtils.toBigDecimal(row[2]))
                    .totalDigital(CurrencyUtils.toBigDecimal(row[3]))
                    .totalRefunded(CurrencyUtils.toBigDecimal(row[4]))
                    .build();
        }

        return PaymentSummaryResponse.builder()
                .totalTransactions(0L)
                .totalRevenue(BigDecimal.ZERO)
                .totalCash(BigDecimal.ZERO)
                .totalDigital(BigDecimal.ZERO)
                .totalRefunded(BigDecimal.ZERO)
                .build();
    }

    // --------
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    @Transactional
    public PaymentResponse refundItems(String paymentId, RefundRequest request) {

        Payment payment = paymentRepository.findByIdWithLock(paymentId)
                .or(() -> paymentRepository.findById(paymentId))
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_NOT_FOUND));

        Authentication refundAuth = SecurityContextHolder.getContext().getAuthentication();
        boolean isManagerOrAdmin = refundAuth != null && refundAuth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())
                        || "ADMIN".equals(a.getAuthority())
                        || "ROLE_MANAGE".equals(a.getAuthority())
                        || "MANAGE".equals(a.getAuthority()));
        if (!isManagerOrAdmin && payment.getMethod() != PaymentMethod.CASH) {
            throw new AppException(ErrorCode.UNAUTHORIZED,
                    "Chỉ Quản lý (MANAGE/ADMIN) mới có quyền hoàn trả giao dịch không phải tiền mặt");
        }

        if (payment.getStatus() == PaymentStatus.REFUNDED || payment.getStatus() == PaymentStatus.FAILED) {
            throw new AppException(ErrorCode.PAYMENT_NOT_REFUNDABLE,
                    "Giao dịch này đã hoàn tiền toàn bộ hoặc không ở trạng thái hợp lệ để hoàn trả.");
        }

        // Lock CustomerProfile BEFORE Product/Ingredient locks to match createPayment's
        // global lock order (no AB-BA deadlock)
        CustomerProfile lockedCustomerProfileForRefund = null;
        if (payment.getUser() != null && payment.getUser().getCustomerProfile() != null
                && payment.getUser().getCustomerProfile().getId() != null) {
            String cpId = payment.getUser().getCustomerProfile().getId();
            lockedCustomerProfileForRefund = customerProfileRepository.findByIdWithLock(cpId)
                    .orElse(payment.getUser().getCustomerProfile());
        }

        Orders order = payment.getOrder();

        BigDecimal grossOrderTotal = order.getOrderDetails().stream()
                .map(d -> {
                    BigDecimal unitPrice = d.getPrice() != null ? d.getPrice()
                            : (d.getProduct() != null && d.getProduct().getPrice() != null
                                    ? d.getProduct().getPrice()
                                    : BigDecimal.ZERO);
                    int qty = d.getQuantity() != null ? d.getQuantity() : 0;
                    return unitPrice.multiply(BigDecimal.valueOf(qty));
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal grossRefundAmount = BigDecimal.ZERO;

        for (RefundItemRequest itemReq : request.getItems()) {

            OrderDetail detail = order.getOrderDetails().stream()
                    .filter(d -> d.getProduct().getId().equals(itemReq.getProductId()))
                    .findFirst()
                    .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_NOT_FOUND));

            int alreadyRefundedQty = detail.getRefundedQuantity();
            int remainingRefundable = detail.getQuantity() - alreadyRefundedQty;

            if (itemReq.getQuantity() <= 0 || itemReq.getQuantity() > remainingRefundable) {
                throw new AppException(ErrorCode.INVALID_REFUND_AMOUNT,
                        "Số lượng hoàn (" + itemReq.getQuantity() + ") vượt quá số lượng còn lại có thể hoàn ("
                                + remainingRefundable + ")");
            }

            detail.setRefundedQuantity(alreadyRefundedQty + itemReq.getQuantity());

            BigDecimal snapshotUnitPrice = detail.getPrice() != null
                    ? detail.getPrice()
                    : detail.getProduct().getPrice();
            BigDecimal itemRefund = snapshotUnitPrice.multiply(BigDecimal.valueOf(itemReq.getQuantity()));
            grossRefundAmount = grossRefundAmount.add(itemRefund);

            // Trả lại stock an toàn và ghi nhận StockMovement (hỗ trợ món chế biến hoàn
            // nguyên liệu)
            Product product = productRepository.findByIdWithLock(detail.getProduct().getId())
                    .orElse(detail.getProduct());
            List<ProductRecipe> productRecipes = (productRecipeRepository != null
                    && product.getProductType() == ProductType.PREPARED)
                            ? productRecipeRepository.findByProduct_Id(product.getId())
                            : List.of();

            if (!productRecipes.isEmpty()) {
                Map<String, BigDecimal> ingRestoreQty = new java.util.TreeMap<>();
                for (ProductRecipe r : productRecipes) {
                    if (r.getIngredient() == null || r.getIngredient().getId() == null)
                        continue;
                    ingRestoreQty.merge(
                            r.getIngredient().getId(),
                            r.getQuantityRequired().multiply(BigDecimal.valueOf(itemReq.getQuantity())),
                            BigDecimal::add);
                }
                List<String> sortedIngIds = new ArrayList<>(ingRestoreQty.keySet());
                Map<String, Product> lockedIngredients = new java.util.HashMap<>();
                if (!sortedIngIds.isEmpty()) {
                    productRepository.findAllByIdWithLock(sortedIngIds)
                            .forEach(ing -> lockedIngredients.put(ing.getId(), ing));
                }
                for (Map.Entry<String, BigDecimal> ingEntry : ingRestoreQty.entrySet()) {
                    Product ing = lockedIngredients.get(ingEntry.getKey());
                    if (ing == null)
                        continue;
                    int beforeIngStock = ing.getStock();
                    int wholeRestored = ing.restoreIngredientRecipeQuantity(ingEntry.getValue());
                    productRepository.save(ing);

                    if (wholeRestored > 0) {
                        if (stockMovementRepository != null) {
                            stockMovementRepository.save(StockMovement.builder()
                                    .product(ing)
                                    .movementType("RECIPE_REFUND")
                                    .referenceId(payment.getId())
                                    .quantityBefore(beforeIngStock)
                                    .quantityChange(+wholeRestored)
                                    .quantityAfter(ing.getStock())
                                    .note("Hoàn nguyên liệu pha chế POS - Đơn " + order.getOrderCode())
                                    .build());
                        }
                        if (outboxPublisher != null) {
                            Map<String, Object> invPayload = new java.util.LinkedHashMap<>();
                            invPayload.put("productId", ing.getId());
                            invPayload.put("productCode", ing.getProductCode());
                            invPayload.put("productName", ing.getName());
                            invPayload.put("movementType", "RECIPE_REFUND");
                            invPayload.put("beforeStock", beforeIngStock);
                            invPayload.put("quantityChange", wholeRestored);
                            invPayload.put("afterStock", ing.getStock());
                            invPayload.put("referenceId", payment.getId());
                            outboxPublisher.publishInCurrentTransaction(
                                    "INVENTORY",
                                    ing.getId(),
                                    PosEventType.INVENTORY_UPDATED,
                                    "product:" + ing.getId(),
                                    order.getOrderCode(),
                                    invPayload);
                        }
                    }
                }
            } else {
                int beforeStock = product.getStock();
                product.addStock(itemReq.getQuantity());
                productRepository.save(product);

                if (stockMovementRepository != null) {
                    StockMovement movement = StockMovement.builder()
                            .product(product)
                            .movementType("REFUND")
                            .referenceId(payment.getId())
                            .quantityBefore(beforeStock)
                            .quantityChange(+itemReq.getQuantity())
                            .quantityAfter(product.getStock())
                            .note("Hoàn trả món POS - Đơn " + order.getOrderCode())
                            .build();
                    stockMovementRepository.save(movement);
                }

                if (outboxPublisher != null) {
                    Map<String, Object> invPayload = new java.util.LinkedHashMap<>();
                    invPayload.put("productId", product.getId());
                    invPayload.put("productCode", product.getProductCode());
                    invPayload.put("productName", product.getName());
                    invPayload.put("movementType", "REFUND");
                    invPayload.put("beforeStock", beforeStock);
                    invPayload.put("quantityChange", itemReq.getQuantity());
                    invPayload.put("afterStock", product.getStock());
                    invPayload.put("referenceId", payment.getId());
                    outboxPublisher.publishInCurrentTransaction(
                            "INVENTORY",
                            product.getId(),
                            PosEventType.INVENTORY_UPDATED,
                            "product:" + product.getId(),
                            order.getOrderCode(),
                            invPayload);
                }
            }
            if (businessMetrics != null) {
                businessMetrics.recordInventoryAdjustment("REFUND", itemReq.getQuantity());
            }
        }

        orderRepository.save(order);

        BigDecimal alreadyTotalRefunded = payment.getTotalRefunded() != null ? payment.getTotalRefunded()
                : BigDecimal.ZERO;
        BigDecimal paidAmount = payment.getAmount() != null ? payment.getAmount() : BigDecimal.ZERO;
        BigDecimal remainingRefundableMoney = paidAmount.subtract(alreadyTotalRefunded).max(BigDecimal.ZERO);

        boolean allItemsFullyRefunded = order.getOrderDetails().stream()
                .allMatch(d -> d.getRefundedQuantity() >= (d.getQuantity() != null ? d.getQuantity() : 0));

        // Prorate net refund proportionally when voucher / loyalty point discount was
        // applied
        BigDecimal refundAmount;
        if (allItemsFullyRefunded) {
            refundAmount = remainingRefundableMoney;
        } else if (grossOrderTotal.compareTo(BigDecimal.ZERO) > 0 && paidAmount.compareTo(grossOrderTotal) != 0) {
            refundAmount = grossRefundAmount.multiply(paidAmount)
                    .divide(grossOrderTotal, 0, RoundingMode.HALF_UP)
                    .min(remainingRefundableMoney);
        } else {
            refundAmount = grossRefundAmount.min(remainingRefundableMoney);
        }

        BigDecimal totalRefunded = alreadyTotalRefunded.add(refundAmount);
        if (totalRefunded.compareTo(paidAmount) > 0) {
            throw new AppException(ErrorCode.INVALID_REFUND_AMOUNT);
        }

        List<RefundRecord> history = new ArrayList<>();
        if (payment.getRefundHistoryJson() != null) {
            try {
                history = Arrays.asList(objectMapper.readValue(
                        payment.getRefundHistoryJson(),
                        RefundRecord[].class));
                history = new ArrayList<>(history);
            } catch (Exception ignored) {
            }
        }

        history.add(RefundRecord.builder()
                .amount(refundAmount)
                .reason(request.getReason())
                .date(LocalDateTime.now())
                .build());

        payment.setTotalRefunded(totalRefunded);
        payment.setRefundHistoryJson(writeAsJson(history));

        if (allItemsFullyRefunded || totalRefunded.compareTo(paidAmount) >= 0) {
            payment.setStatus(PaymentStatus.REFUNDED);
        } else {
            payment.setStatus(PaymentStatus.PARTIALLY_REFUNDED);
        }

        payment = paymentRepository.save(payment);
        final String savedPaymentId = payment.getId();

        if (paymentRefundRepository != null && refundAmount.compareTo(BigDecimal.ZERO) > 0) {
            String refundActor = refundAuth != null && refundAuth.isAuthenticated() ? refundAuth.getName() : "SYSTEM";
            paymentRefundRepository.save(PaymentRefund.builder()
                    .paymentId(savedPaymentId)
                    .orderId(order.getId())
                    .refundAmount(refundAmount)
                    .refundMethod(payment.getMethod() != null ? payment.getMethod() : PaymentMethod.CASH)
                    .terminalId(payment.getTerminalId())
                    .refundedBy(refundActor)
                    .reason(request.getReason())
                    .refundDate(LocalDateTime.now())
                    .build());
        }

        // Claw back loyalty points proportional to the refunded share so points cannot
        // be farmed via refunds
        if (payment.getUser() != null && payment.getEarnedPoints() != null && payment.getEarnedPoints() > 0
                && paidAmount.compareTo(BigDecimal.ZERO) > 0 && refundAmount.compareTo(BigDecimal.ZERO) > 0) {
            int earned = payment.getEarnedPoints();
            int targetCumulativeRevoked = (allItemsFullyRefunded || totalRefunded.compareTo(paidAmount) >= 0)
                    ? earned
                    : BigDecimal.valueOf(earned).multiply(totalRefunded)
                            .divide(paidAmount, 0, RoundingMode.DOWN)
                            .intValue();
            int previouslyRevoked = 0;
            if (loyaltyTransactionRepository != null && savedPaymentId != null) {
                // Count prior REFUND clawbacks linked to this payment
                CustomerProfile existingCp = payment.getUser().getCustomerProfile();
                if (existingCp != null && existingCp.getId() != null) {
                    previouslyRevoked = loyaltyTransactionRepository
                            .findByCustomerProfile_IdOrderByCreatedAtDesc(existingCp.getId(), PageRequest.of(0, 50))
                            .getContent().stream()
                            .filter(tx -> "REFUND".equals(tx.getTransactionType())
                                    && savedPaymentId.equals(tx.getReferenceId()))
                            .mapToInt(tx -> Math.abs(tx.getPointsChange()))
                            .sum();
                }
            }
            int deltaRevoke = Math.max(0, targetCumulativeRevoked - previouslyRevoked);
            CustomerProfile cp = lockedCustomerProfileForRefund != null
                    ? lockedCustomerProfileForRefund
                    : payment.getUser().getCustomerProfile();
            if (deltaRevoke > 0 && cp != null && cp.getId() != null) {
                CustomerProfile lockedCp = lockedCustomerProfileForRefund != null
                        ? lockedCustomerProfileForRefund
                        : customerProfileRepository.findByIdWithLock(cp.getId()).orElse(cp);
                int actualDeducted = Math.min(deltaRevoke, Math.max(0, lockedCp.getLoyaltyPoints()));
                if (actualDeducted > 0) {
                    int newBalance = lockedCp.getLoyaltyPoints() - actualDeducted;
                    lockedCp.setLoyaltyPoints(newBalance);
                    lockedCp.setMembershipLevel(resolveMembershipTierAfterAdjustment(newBalance));
                    customerProfileRepository.save(lockedCp);

                    if (loyaltyTransactionRepository != null) {
                        loyaltyTransactionRepository.save(LoyaltyTransaction.builder()
                                .customerProfile(lockedCp)
                                .referenceId(payment.getId())
                                .transactionType("REFUND")
                                .pointsChange(-actualDeducted)
                                .balanceAfter(newBalance)
                                .idempotencyKey("REFUND-" + payment.getId() + "-" + history.size())
                                .note("Thu hồi điểm tích lũy do hoàn trả đơn " + order.getOrderCode())
                                .build());
                    }
                }
            }
        }

        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictAfterSaleOrRefund();
        }

        return paymentMapper.toPaymentResponse(payment);
    }

    private String writeAsJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "[]";
        }
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    public List<RefundRecord> getRefundHistory(String paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_NOT_FOUND));

        if (payment.getRefundHistoryJson() == null) {
            return List.of();
        }

        try {
            return Arrays.asList(objectMapper.readValue(payment.getRefundHistoryJson(), RefundRecord[].class));
        } catch (Exception e) {
            throw new AppException(ErrorCode.JSON_PARSE_ERROR);
        }
    }

    // ----
    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    @Transactional(readOnly = true)
    public ResponseEntity<String> exportInvoiceHtml(String paymentId) {

        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_NOT_FOUND));

        org.springframework.security.core.Authentication auth = org.springframework.security.core.context.SecurityContextHolder
                .getContext().getAuthentication();
        String username = auth != null ? auth.getName() : "Guest";

        Orders order = payment.getOrder();

        PaymentResponse paymentRes = paymentMapper.toPaymentResponse(payment);
        OrderResponse orderRes = orderMapper.toResponse(order);

        String html = ThermalReceiptRenderer.render(paymentRes, orderRes, username);

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .body(html);
    }

    // ------------------------ Helper methods ------------------------

    private void validateCustomerAccess(String targetUserId) {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        }
        boolean isStaff = auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN")
                        || a.getAuthority().equals("ROLE_MANAGE")
                        || a.getAuthority().equals("ROLE_EMPLOYEE")
                        || a.getAuthority().equals("ADMIN")
                        || a.getAuthority().equals("MANAGE")
                        || a.getAuthority().equals("EMPLOYEE"));
        if (!isStaff) {
            String currentUsername = auth.getName();
            User caller = userRepository.findByUsername(currentUsername)
                    .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));
            if (!caller.getId().equals(targetUserId)) {
                throw new AppException(ErrorCode.UNAUTHORIZED,
                        "Bạn không có quyền truy cập dữ liệu của khách hàng khác");
            }
        }
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE') or hasRole('CUSTOMER')")
    public Page<PaymentResponse> getPaymentsByUserId(String userId, int page, int size) {
        validateCustomerAccess(userId);
        Pageable pageable = PageRequest.of(Math.max(0, page - 1), size);
        return paymentRepository.findByUserId(userId, pageable)
                .map(paymentMapper::toPaymentResponse);
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE') or hasRole('CUSTOMER')")
    public CustomerHistoryResponse getCustomerHistoryStats(String userId) {
        validateCustomerAccess(userId);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

        Object statsObj = paymentRepository.getCustomerSpendingStats(userId);
        long totalOrders = 0L;
        BigDecimal totalSpent = BigDecimal.ZERO;
        LocalDateTime lastPurchaseDate = null;

        Object[] row = null;
        if (statsObj instanceof Object[]) {
            row = (Object[]) statsObj;
        } else if (statsObj instanceof List<?> list && !list.isEmpty()) {
            Object first = list.get(0);
            if (first instanceof Object[]) {
                row = (Object[]) first;
            }
        }

        if (row != null && row.length >= 3) {
            totalOrders = row[0] != null ? ((Number) row[0]).longValue() : 0L;
            totalSpent = CurrencyUtils.toBigDecimal(row[1]);
            lastPurchaseDate = row[2] != null ? (LocalDateTime) row[2] : null;
        }

        int loyaltyPoints = 0;
        String membershipLevel = "NONE";
        if (user.getCustomerProfile() != null) {
            loyaltyPoints = user.getCustomerProfile().getLoyaltyPoints();
            membershipLevel = user.getCustomerProfile().getMembershipLevel() != null
                    ? user.getCustomerProfile().getMembershipLevel()
                    : "NONE";
        }

        return CustomerHistoryResponse.builder()
                .totalOrders(totalOrders)
                .totalSpent(totalSpent)
                .lastPurchaseDate(lastPurchaseDate)
                .loyaltyPoints(loyaltyPoints)
                .membershipLevel(membershipLevel)
                .build();
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional
    public CustomerHistoryResponse adjustLoyaltyPoints(String userId, LoyaltyAdjustmentRequest request) {
        if (request == null || request.getPointsChange() == null || request.getPointsChange() == 0) {
            throw new AppException(ErrorCode.LOYALTY_ADJUSTMENT_INVALID);
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

        CustomerProfile profile = user.getCustomerProfile();
        if (profile == null) {
            if (request.getPointsChange() < 0) {
                throw new AppException(ErrorCode.LOYALTY_ADJUSTMENT_INVALID,
                        "Tài khoản hiện có 0 điểm, không thể thu hồi thêm.");
            }
            profile = ensureCustomerProfileForUser(user);
        }

        CustomerProfile lockedProfile = profile.getId() != null
                ? customerProfileRepository.findByIdWithLock(profile.getId()).orElse(profile)
                : profile;

        int beforePoints = lockedProfile.getLoyaltyPoints();
        int delta = request.getPointsChange();
        int afterPoints = beforePoints + delta;
        if (afterPoints < 0) {
            throw new AppException(ErrorCode.LOYALTY_ADJUSTMENT_INVALID,
                    "Số điểm thu hồi vượt quá số dư hiện tại (" + beforePoints + " điểm).");
        }

        lockedProfile.setLoyaltyPoints(afterPoints);
        lockedProfile.setMembershipLevel(resolveMembershipTierAfterAdjustment(afterPoints));
        lockedProfile = customerProfileRepository.save(lockedProfile);
        user.setCustomerProfile(lockedProfile);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String actorUsername = (auth != null && auth.isAuthenticated() && auth.getName() != null)
                ? auth.getName()
                : "SYSTEM";
        String cleanReason = request.getReason() != null ? request.getReason().trim() : "";
        String fullNote = actorUsername + ": " + cleanReason;
        if (fullNote.length() > 255) {
            fullNote = fullNote.substring(0, 255);
        }

        LoyaltyTransaction adjustTx = LoyaltyTransaction.builder()
                .customerProfile(lockedProfile)
                .referenceId(actorUsername)
                .transactionType("ADJUSTMENT")
                .pointsChange(delta)
                .balanceAfter(afterPoints)
                .idempotencyKey("ADJ-" + java.util.UUID.randomUUID())
                .note(fullNote)
                .build();
        loyaltyTransactionRepository.save(adjustTx);

        if (outboxPublisher != null) {
            Map<String, Object> adjPayload = new java.util.LinkedHashMap<>();
            adjPayload.put("actor", actorUsername);
            adjPayload.put("userId", user.getId());
            adjPayload.put("customerName", user.getFullName());
            adjPayload.put("userPhone", user.getPhone());
            adjPayload.put("customerProfileId", lockedProfile.getId());
            adjPayload.put("pointsBefore", beforePoints);
            adjPayload.put("pointsChange", delta);
            adjPayload.put("balanceAfter", afterPoints);
            adjPayload.put("reason", cleanReason);
            outboxPublisher.publishInCurrentTransaction(
                    "LOYALTY",
                    lockedProfile.getId() != null ? lockedProfile.getId() : user.getId(),
                    PosEventType.LOYALTY_POINTS_ADJUSTED,
                    "user:" + user.getId(),
                    lockedProfile.getId() != null ? lockedProfile.getId() : user.getId(),
                    adjPayload);
        }

        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictAfterSaleOrRefund();
        }

        return getCustomerHistoryStats(userId);
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE') or hasRole('CUSTOMER')")
    public Page<LoyaltyTransactionResponse> getLoyaltyTransactions(String userId, int page, int size) {
        validateCustomerAccess(userId);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

        if (user.getCustomerProfile() == null || user.getCustomerProfile().getId() == null) {
            return Page.empty();
        }

        Pageable pageable = PageRequest.of(Math.max(0, page - 1), Math.max(1, size));
        return loyaltyTransactionRepository
                .findByCustomerProfile_IdOrderByCreatedAtDesc(user.getCustomerProfile().getId(), pageable)
                .map(tx -> LoyaltyTransactionResponse.builder()
                        .id(tx.getId())
                        .transactionType(tx.getTransactionType())
                        .pointsChange(tx.getPointsChange())
                        .balanceAfter(tx.getBalanceAfter())
                        .referenceId(tx.getReferenceId())
                        .note(tx.getNote())
                        .createdAt(tx.getCreatedAt())
                        .build());
    }

    private String resolveMembershipTierAfterAdjustment(int points) {
        if (points >= 2000)
            return "PLATINUM";
        if (points >= 500)
            return "GOLD";
        if (points >= 100)
            return "SILVER";
        if (points > 0)
            return "MEMBER";
        return "NONE";
    }

    private String normalizeTerminalFilter(String terminalId) {
        if (terminalId == null || terminalId.isBlank() || "ALL".equalsIgnoreCase(terminalId.trim())) {
            return null;
        }
        return terminalId.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private CustomerProfile ensureCustomerProfileForUser(User user) {
        if (user == null) {
            return null;
        }
        CustomerProfile profile = user.getCustomerProfile();
        if (profile == null) {
            profile = CustomerProfile.builder()
                    .user(user)
                    .loyaltyPoints(0)
                    .membershipLevel("NONE")
                    .build();
            profile = customerProfileRepository.save(profile);
            user.setCustomerProfile(profile);
        }
        ensureCustomerRole(user);
        return profile;
    }

    private void ensureCustomerRole(User user) {
        boolean alreadyCustomer = user.getRoles() != null && user.getRoles().stream()
                .anyMatch(r -> r.getName() != null && ("CUSTOMER".equalsIgnoreCase(r.getName())
                        || "ROLE_CUSTOMER".equalsIgnoreCase(r.getName())));
        if (alreadyCustomer || roleRepository == null) {
            return;
        }
        roleRepository.findByName("CUSTOMER").ifPresent(customerRole -> {
            Set<Role> updatedRoles = user.getRoles() != null
                    ? new HashSet<>(user.getRoles())
                    : new HashSet<>();
            updatedRoles.add(customerRole);
            user.setRoles(updatedRoles);
            userRepository.save(user);
        });
    }

    private String generateTransactionId() {
        String datePart = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        String randomPart = java.util.UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        return "TXN-" + datePart + "-" + randomPart;
    }
}
