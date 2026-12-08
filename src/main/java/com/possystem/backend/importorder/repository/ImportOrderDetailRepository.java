package com.possystem.backend.importorder.repository;

import com.possystem.backend.importorder.entity.ImportOrderDetail;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ImportOrderDetailRepository
        extends JpaRepository<ImportOrderDetail, String> {

    @EntityGraph(attributePaths = "product")
    Page<ImportOrderDetail> findByImportOrderId(String orderId, Pageable pageable);

    @EntityGraph(attributePaths = "product")
    Optional<ImportOrderDetail> findByIdAndImportOrderId(String detailId, String orderId);

    boolean existsByProductId(String productId);

    /**
     * Tổng số lượng đang chờ nhập kho cho từng sản phẩm trên mọi phiếu chưa hoàn tất
     * (DRAFT, RECEIVING, PARTIALLY_IMPORTED) nhằm tránh tạo phiếu nhập tự động trùng lặp.
     */
    @Query("""
        SELECT d.product.id, COALESCE(SUM(d.quantity - d.confirmedQuantity), 0)
        FROM ImportOrderDetail d
        WHERE d.importOrder.status IN (
            com.possystem.backend.common.enums.ImportStatus.DRAFT,
            com.possystem.backend.common.enums.ImportStatus.RECEIVING,
            com.possystem.backend.common.enums.ImportStatus.PARTIALLY_IMPORTED
        )
          AND d.quantity > d.confirmedQuantity
        GROUP BY d.product.id
    """)
    List<Object[]> findAllPendingIncomingQuantities();

    /**
     * Danh sách productId đang nằm trong phiếu DRAFT chờ quản lý kiểm tra & duyệt,
     * tránh ghi đè/cộng dồn làm sai lệch số lượng quản lý vừa chỉnh tay.
     */
    @Query("""
        SELECT DISTINCT d.product.id
        FROM ImportOrderDetail d
        WHERE d.importOrder.status = com.possystem.backend.common.enums.ImportStatus.DRAFT
    """)
    List<String> findProductIdsInOpenDrafts();

    /**
     * Danh sách productId đã có phiếu nhập (không phải CANCELLED) được tạo/cập nhật kể từ mốc thời gian since (VD: đầu ngày hôm nay),
     * đảm bảo mỗi ngày không tạo lặp lại nhiều lần nếu quản lý vừa duyệt đặt với số lượng tùy chỉnh.
     */
    @Query("""
        SELECT DISTINCT d.product.id
        FROM ImportOrderDetail d
        WHERE d.importOrder.status NOT IN (
            com.possystem.backend.common.enums.ImportStatus.CANCELLED,
            com.possystem.backend.common.enums.ImportStatus.IMPORTED
        )
          AND d.importOrder.importDate >= :since
    """)
    List<String> findProductIdsOrderedSince(@org.springframework.data.repository.query.Param("since") LocalDateTime since);
}
