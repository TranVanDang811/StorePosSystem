package com.possystem.backend.order.repository;

import com.possystem.backend.common.enums.OrderStatus;
import com.possystem.backend.order.entity.Orders;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

@Repository
public interface OrderRepository extends JpaRepository<Orders, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Orders o WHERE o.id = :id")
    Optional<Orders> findByIdWithLock(@Param("id") String id);

    Optional<Orders> findByOrderCode(String orderCode);

    List<Orders> findAllByCreatedAtBetween(LocalDateTime start, LocalDateTime end);

    // 🔹 Lấy danh sách đơn hàng trong khoảng thời gian
    List<Orders> findByCreatedAtBetween(LocalDateTime start, LocalDateTime end);

    @Query("""
            SELECT p.name AS productName, SUM(od.quantity - od.refundedQuantity) AS totalQuantity, SUM(CASE WHEN od.quantity > 0 THEN (od.totalPrice * (od.quantity - od.refundedQuantity)) / od.quantity ELSE 0 END) AS totalRevenue,
                   COALESCE(c.name, 'Đồ uống') AS categoryName, p.imageUrl AS imageUrl, p.price AS price, p.stock AS currentStock, p.id AS productId
            FROM Orders o
            JOIN o.orderDetails od
            JOIN od.product p
            LEFT JOIN p.category c
            WHERE FUNCTION('DATE', COALESCE(o.createdAt, o.updatedAt)) = :date
              AND o.status = com.possystem.backend.common.enums.OrderStatus.PAID
            GROUP BY p.id, p.name, c.name, p.imageUrl, p.price, p.stock
            HAVING SUM(od.quantity - od.refundedQuantity) > 0
            ORDER BY totalQuantity DESC
            """)
    List<Object[]> findTopSellingProducts(@Param("date") LocalDate date);

    @Query("""
            SELECT p.name AS productName, SUM(od.quantity - od.refundedQuantity) AS totalQuantity, SUM(CASE WHEN od.quantity > 0 THEN (od.totalPrice * (od.quantity - od.refundedQuantity)) / od.quantity ELSE 0 END) AS totalRevenue,
                   COALESCE(c.name, 'Đồ uống') AS categoryName, p.imageUrl AS imageUrl, p.price AS price, p.stock AS currentStock, p.id AS productId
            FROM Orders o
            JOIN o.orderDetails od
            JOIN od.product p
            LEFT JOIN p.category c
            WHERE COALESCE(o.createdAt, o.updatedAt) >= :startDate
              AND COALESCE(o.createdAt, o.updatedAt) < :endDate
              AND o.status = com.possystem.backend.common.enums.OrderStatus.PAID
            GROUP BY p.id, p.name, c.name, p.imageUrl, p.price, p.stock
            HAVING SUM(od.quantity - od.refundedQuantity) > 0
            ORDER BY totalQuantity DESC
            """)
    List<Object[]> findTopSellingProductsBetween(
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate);

    @Query("""
            SELECT p.name, SUM(od.quantity - od.refundedQuantity) AS totalQuantity, SUM(CASE WHEN od.quantity > 0 THEN (od.totalPrice * (od.quantity - od.refundedQuantity)) / od.quantity ELSE 0 END) AS totalRevenue,
                   COALESCE(c.name, 'Đồ uống') AS categoryName, p.imageUrl AS imageUrl, p.price AS price, p.stock AS currentStock, p.id AS productId
            FROM OrderDetail od
            JOIN od.product p
            LEFT JOIN p.category c
            JOIN od.order o
            WHERE o.createdAt >= :#{#month.atDay(1).atStartOfDay()}
              AND o.createdAt < :#{#month.plusMonths(1).atDay(1).atStartOfDay()}
              AND o.status = com.possystem.backend.common.enums.OrderStatus.PAID
            GROUP BY p.id, p.name, c.name, p.imageUrl, p.price, p.stock
            HAVING SUM(od.quantity - od.refundedQuantity) > 0
            ORDER BY totalQuantity DESC
            """)
    List<Object[]> findTopSellingProductsByMonth(@Param("month") YearMonth month);

    Page<Orders> findByStatus(OrderStatus status, Pageable pageable);

    List<Orders> findByStatusAndCreatedAtBefore(OrderStatus status, LocalDateTime time);

    long countByCreatedAtBetween(LocalDateTime start, LocalDateTime end);

    List<Orders> findTop5ByOrderByCreatedAtDesc();

    List<Orders> findTop10ByOrderByCreatedAtDesc();

    @Query("""
            SELECT o
            FROM Orders o
            WHERE o.orderCode LIKE :prefix%
            ORDER BY o.orderCode DESC
            """)
    List<Orders> findLastOrderCodeOfDay(@Param("prefix") String prefix, Pageable pageable);

    @Query("""
            SELECT o FROM Orders o
            WHERE
            (:fromDate IS NULL OR o.createdAt >= :fromDate)
            AND (:toDate IS NULL OR o.createdAt <= :toDate)
            AND (:status IS NULL OR o.status = :status)
            AND (:terminalId IS NULL OR COALESCE(o.terminalId, (SELECT MAX(p.terminalId) FROM Payment p WHERE p.order = o)) = :terminalId)
            AND (
                :keyword IS NULL OR
                LOWER(o.id) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                LOWER(o.orderCode) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                LOWER(COALESCE(o.discountCode, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
            )
            ORDER BY o.createdAt DESC
            """)
    Page<Orders> filterOrders(
            @Param("fromDate") LocalDateTime fromDate,
            @Param("toDate") LocalDateTime toDate,
            @Param("status") OrderStatus status,
            @Param("keyword") String keyword,
            @Param("terminalId") String terminalId,
            Pageable pageable);

    @Query("""
            SELECT
                COUNT(o),
                COUNT(CASE WHEN o.status = com.possystem.backend.common.enums.OrderStatus.PAID THEN 1 END),
                COUNT(CASE WHEN o.status = com.possystem.backend.common.enums.OrderStatus.PENDING THEN 1 END),
                COUNT(CASE WHEN o.status = com.possystem.backend.common.enums.OrderStatus.HOLD THEN 1 END),
                COUNT(CASE WHEN o.status = com.possystem.backend.common.enums.OrderStatus.CANCELED THEN 1 END),
                SUM(CASE WHEN o.status = com.possystem.backend.common.enums.OrderStatus.PAID THEN COALESCE(o.finalAmount, o.totalPrice) END)
            FROM Orders o
            WHERE
            (:fromDate IS NULL OR o.createdAt >= :fromDate)
            AND (:toDate IS NULL OR o.createdAt <= :toDate)
            AND (:status IS NULL OR o.status = :status)
            AND (:terminalId IS NULL OR COALESCE(o.terminalId, (SELECT MAX(p.terminalId) FROM Payment p WHERE p.order = o)) = :terminalId)
            AND (
                :keyword IS NULL OR
                LOWER(o.id) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                LOWER(o.orderCode) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                LOWER(COALESCE(o.discountCode, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
            )
            """)
    Object getOrderSummaryStats(
            @Param("fromDate") LocalDateTime fromDate,
            @Param("toDate") LocalDateTime toDate,
            @Param("status") OrderStatus status,
            @Param("keyword") String keyword,
            @Param("terminalId") String terminalId);

}