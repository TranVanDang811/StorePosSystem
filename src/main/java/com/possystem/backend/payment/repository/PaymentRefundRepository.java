package com.possystem.backend.payment.repository;

import com.possystem.backend.common.enums.PaymentMethod;
import com.possystem.backend.payment.entity.PaymentRefund;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface PaymentRefundRepository extends JpaRepository<PaymentRefund, String> {

    List<PaymentRefund> findByPaymentIdOrderByRefundDateAsc(String paymentId);

    @Query("""
        SELECT COALESCE(SUM(pr.refundAmount), 0)
        FROM PaymentRefund pr
        WHERE pr.refundDate >= :start
          AND pr.refundDate < :end
          AND pr.refundMethod = :method
          AND (:terminalId IS NULL OR pr.terminalId = :terminalId)
    """)
    BigDecimal sumRefundsByMethodAndTerminalBetween(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end,
            @Param("method") PaymentMethod method,
            @Param("terminalId") String terminalId);

    @Query("""
        SELECT COALESCE(SUM(pr.refundAmount), 0)
        FROM PaymentRefund pr
        WHERE pr.refundDate >= :start
          AND pr.refundDate < :end
    """)
    BigDecimal sumTotalRefundsBetween(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end);
}
