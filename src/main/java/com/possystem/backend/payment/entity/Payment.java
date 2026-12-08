package com.possystem.backend.payment.entity;

import com.possystem.backend.common.entity.AbstractEntity;
import com.possystem.backend.common.enums.PaymentMethod;
import com.possystem.backend.common.enums.PaymentStatus;
import com.possystem.backend.order.entity.Orders;
import com.possystem.backend.user.entity.User;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Entity
public class Payment extends AbstractEntity {
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = true)
    User user;
    @Column(nullable = false)
    BigDecimal amount; // Tổng tiền thanh toán
    @Column(precision = 15, scale = 2)
    BigDecimal pointDiscount;
    Integer earnedPoints;
    @Builder.Default
    Integer usedPoints = 0;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    PaymentMethod method; // CASH, CREDIT_CARD, MOMO...

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    PaymentStatus status; // PENDING, SUCCESS, FAILED, REFUNDED

    @Column(nullable = false)
    LocalDateTime paymentDate; // Thời gian thanh toán

    String transactionId; // Mã giao dịch (cổng thanh toán)

    @Column(name = "idempotency_key", length = 100, unique = true)
    String idempotencyKey; // Khóa chống trùng lặp thanh toán

    @Column(name = "terminal_id", length = 50)
    String terminalId; // Quầy thanh toán POS

    String note; // Ghi chú

    @Column(precision = 15, scale = 2)
    BigDecimal cashReceived;  // Số tiền khách đưa

    @Column(precision = 15, scale = 2)
    BigDecimal changeAmount;  // Số tiền thối lại

    @Builder.Default
    BigDecimal totalRefunded = BigDecimal.ZERO; // tổng tiền đã hoàn

    @Version
    @Builder.Default
    Long version = 0L;

    @Column(columnDefinition = "TEXT")
    String refundHistoryJson; // JSON lưu danh sách các lần hoàn tiền

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    Orders order;
}
