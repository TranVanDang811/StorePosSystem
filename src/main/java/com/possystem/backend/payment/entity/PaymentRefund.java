package com.possystem.backend.payment.entity;

import com.possystem.backend.common.enums.PaymentMethod;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Immutable ledger record of each refund operation so shift cash drawers
 * and daily revenue/refund reports account by actual refund time and terminal.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Entity
@Table(name = "payment_refund", indexes = {
        @Index(name = "idx_payment_refund_payment", columnList = "payment_id"),
        @Index(name = "idx_payment_refund_drawer", columnList = "refund_date, refund_method, terminal_id")
})
public class PaymentRefund {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    String id;

    @Column(name = "payment_id", nullable = false, length = 64)
    String paymentId;

    @Column(name = "order_id", nullable = false, length = 64)
    String orderId;

    @Column(name = "refund_amount", nullable = false, precision = 15, scale = 2)
    BigDecimal refundAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "refund_method", nullable = false, length = 30)
    PaymentMethod refundMethod;

    @Column(name = "terminal_id", length = 50)
    String terminalId;

    @Column(name = "shift_id", length = 64)
    String shiftId;

    @Column(name = "refunded_by", length = 100)
    String refundedBy;

    @Column(length = 255)
    String reason;

    @Column(name = "refund_date", nullable = false)
    LocalDateTime refundDate;

    @Column(name = "created_at")
    LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (refundDate == null) {
            refundDate = now;
        }
        if (createdAt == null) {
            createdAt = now;
        }
    }
}
