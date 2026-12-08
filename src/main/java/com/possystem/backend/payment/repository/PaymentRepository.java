package com.possystem.backend.payment.repository;

import com.possystem.backend.common.enums.PaymentMethod;
import com.possystem.backend.common.enums.PaymentStatus;
import com.possystem.backend.payment.entity.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.id = :id")
    Optional<Payment> findByIdWithLock(@Param("id") String id);

    Payment findByOrder_Id(String orderId);
    List<Payment> findByOrder_IdIn(java.util.Collection<String> orderIds);

    java.util.Optional<Payment> findByIdempotencyKey(String idempotencyKey);
    boolean existsByIdempotencyKey(String idempotencyKey);

    List<Payment> findByPaymentDateBetween(LocalDateTime start, LocalDateTime end);

    @Query("""
SELECT COALESCE(SUM(p.amount - COALESCE(p.totalRefunded, 0)), 0)
FROM Payment p
WHERE p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')
AND p.paymentDate >= :start AND p.paymentDate < :end
""")
    BigDecimal getRevenueBetween(LocalDateTime start, LocalDateTime end);

    @Query("""
SELECT FUNCTION('DATE', p.paymentDate), COALESCE(SUM(p.amount - COALESCE(p.totalRefunded, 0)), 0)
FROM Payment p
WHERE p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')
AND p.paymentDate >= :start AND p.paymentDate < :end
GROUP BY FUNCTION('DATE', p.paymentDate)
""")
    List<Object[]> getDailyRevenueBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Query("""
SELECT COALESCE(SUM(pr.refundAmount), 0)
FROM PaymentRefund pr
WHERE pr.refundDate >= :start AND pr.refundDate < :end
""")
    BigDecimal getTotalRefundBetween(LocalDateTime start, LocalDateTime end);

    @Query("""
SELECT p.method, COALESCE(SUM(p.amount - COALESCE(p.totalRefunded, 0)), 0)
FROM Payment p
WHERE p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')
AND p.paymentDate >= :start AND p.paymentDate < :end
GROUP BY p.method
""")
    List<Object[]> getRevenueByMethodBetween(LocalDateTime start, LocalDateTime end);

    @Query("""
SELECT COUNT(DISTINCT p.user.id)
FROM Payment p
WHERE p.user IS NOT NULL
AND p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')
AND p.paymentDate BETWEEN :start AND :end
""")
    long countMemberCustomersToday(LocalDateTime start, LocalDateTime end);

    @Query("""
SELECT COUNT(p)
FROM Payment p
WHERE p.user IS NULL
AND p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')
AND p.paymentDate BETWEEN :start AND :end
""")
    long countGuestCustomersToday(LocalDateTime start, LocalDateTime end);

    @Query("""
SELECT COALESCE(SUM(p.amount), 0)
FROM Payment p
WHERE p.method = 'CASH'
AND p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED', 'REFUNDED')
AND p.paymentDate BETWEEN :start AND :end
""")
    BigDecimal sumCashByShift(LocalDateTime start, LocalDateTime end);

    @Query("""
SELECT COALESCE(SUM(p.amount), 0)
FROM Payment p
WHERE p.method = 'CASH'
AND p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED', 'REFUNDED')
AND p.paymentDate BETWEEN :start AND :end
AND (:terminalId IS NULL OR p.terminalId = :terminalId)
""")
    BigDecimal sumCashByShiftAndTerminal(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end, @Param("terminalId") String terminalId);

    @Query("""
SELECT COUNT(p)
FROM Payment p
WHERE p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')
AND p.paymentDate BETWEEN :start AND :end
""")
    long countPaidOrders(LocalDateTime start, LocalDateTime end);

    @Query("""
SELECT COUNT(p)
FROM Payment p
WHERE p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')
AND p.paymentDate BETWEEN :start AND :end
AND (:terminalId IS NULL OR p.terminalId = :terminalId)
""")
    long countPaidOrdersByTerminal(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end, @Param("terminalId") String terminalId);

    @Query("""
SELECT COUNT(DISTINCT p.user.id)
FROM Payment p
WHERE p.user IS NOT NULL
AND p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')
AND p.paymentDate BETWEEN :start AND :end
""")
    long countCustomers(LocalDateTime start, LocalDateTime end);

    @Query("""
SELECT COUNT(DISTINCT p.user.id)
FROM Payment p
WHERE p.user IS NOT NULL
AND p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')
AND p.paymentDate BETWEEN :start AND :end
AND (:terminalId IS NULL OR p.terminalId = :terminalId)
""")
    long countCustomersByTerminal(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end, @Param("terminalId") String terminalId);

    @Query("""
SELECT COALESCE(SUM(pr.refundAmount), 0)
FROM PaymentRefund pr
WHERE pr.refundMethod = com.possystem.backend.common.enums.PaymentMethod.CASH
AND pr.refundDate >= :start AND pr.refundDate < :end
""")
    BigDecimal sumCashRefunds(LocalDateTime start, LocalDateTime end);

    @Query("""
SELECT COALESCE(SUM(pr.refundAmount), 0)
FROM PaymentRefund pr
WHERE pr.refundMethod = com.possystem.backend.common.enums.PaymentMethod.CASH
AND pr.refundDate >= :start AND pr.refundDate < :end
AND (:terminalId IS NULL OR pr.terminalId = :terminalId)
""")
    BigDecimal sumCashRefundsByTerminal(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end, @Param("terminalId") String terminalId);

    @EntityGraph(attributePaths = {"order", "user", "user.customerProfile", "user.employeeProfile"})
    @Query("""
SELECT p FROM Payment p
LEFT JOIN p.user u
LEFT JOIN p.order o
WHERE 
(:fromDate IS NULL OR p.paymentDate >= :fromDate)
AND (:toDate IS NULL OR p.paymentDate <= :toDate)
AND (:status IS NULL OR p.status = :status)
AND (:method IS NULL OR p.method = :method)
AND (:terminalId IS NULL OR p.terminalId = :terminalId)
AND (
    :keyword IS NULL OR
    LOWER(p.id) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
    LOWER(o.id) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
    LOWER(COALESCE(p.transactionId, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
    LOWER(COALESCE(u.fullName, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
    LOWER(COALESCE(u.phone, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
)
ORDER BY p.paymentDate DESC
""")
    Page<Payment> filterPayments(
            @Param("fromDate") LocalDateTime fromDate,
            @Param("toDate") LocalDateTime toDate,
            @Param("status") PaymentStatus status,
            @Param("method") PaymentMethod method,
            @Param("keyword") String keyword,
            @Param("terminalId") String terminalId,
            Pageable pageable
    );

    @Query("""
SELECT 
    COUNT(p),
    SUM(CASE WHEN p.status IN (com.possystem.backend.common.enums.PaymentStatus.SUCCESS, com.possystem.backend.common.enums.PaymentStatus.PARTIALLY_REFUNDED) THEN (p.amount - COALESCE(p.totalRefunded, 0)) END),
    SUM(CASE WHEN p.status IN (com.possystem.backend.common.enums.PaymentStatus.SUCCESS, com.possystem.backend.common.enums.PaymentStatus.PARTIALLY_REFUNDED) AND p.method = com.possystem.backend.common.enums.PaymentMethod.CASH THEN (p.amount - COALESCE(p.totalRefunded, 0)) END),
    SUM(CASE WHEN p.status IN (com.possystem.backend.common.enums.PaymentStatus.SUCCESS, com.possystem.backend.common.enums.PaymentStatus.PARTIALLY_REFUNDED) AND p.method != com.possystem.backend.common.enums.PaymentMethod.CASH THEN (p.amount - COALESCE(p.totalRefunded, 0)) END),
    SUM(p.totalRefunded)
FROM Payment p
LEFT JOIN p.user u
LEFT JOIN p.order o
WHERE 
(:fromDate IS NULL OR p.paymentDate >= :fromDate)
AND (:toDate IS NULL OR p.paymentDate <= :toDate)
AND (:status IS NULL OR p.status = :status)
AND (:method IS NULL OR p.method = :method)
AND (:terminalId IS NULL OR p.terminalId = :terminalId)
AND (
    :keyword IS NULL OR
    LOWER(p.id) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
    LOWER(o.id) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
    LOWER(COALESCE(p.transactionId, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
    LOWER(COALESCE(u.fullName, '')) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
    LOWER(COALESCE(u.phone, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
)
""")
    Object getPaymentSummaryStats(
            @Param("fromDate") LocalDateTime fromDate,
            @Param("toDate") LocalDateTime toDate,
            @Param("status") PaymentStatus status,
            @Param("method") PaymentMethod method,
            @Param("keyword") String keyword,
            @Param("terminalId") String terminalId
    );

    @EntityGraph(attributePaths = {"order", "user", "user.customerProfile", "user.employeeProfile"})
    @Query("""
        SELECT p FROM Payment p
        WHERE p.user.id = :userId
        ORDER BY p.paymentDate DESC
    """)
    Page<Payment> findByUserId(@Param("userId") String userId, Pageable pageable);

    @Query("""
        SELECT COUNT(p), COALESCE(SUM(p.amount - COALESCE(p.totalRefunded, 0)), 0.0), MAX(p.paymentDate)
        FROM Payment p
        WHERE p.user.id = :userId AND p.status IN (com.possystem.backend.common.enums.PaymentStatus.SUCCESS, com.possystem.backend.common.enums.PaymentStatus.PARTIALLY_REFUNDED)
    """)
    Object getCustomerSpendingStats(@Param("userId") String userId);

    long countByUser_IdAndStatusAndPaymentDateBetween(
            String userId,
            PaymentStatus status,
            LocalDateTime start,
            LocalDateTime end
    );
}
