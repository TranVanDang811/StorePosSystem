package com.possystem.backend.importorder.service.impl;

import com.possystem.backend.common.cache.CacheInvalidationService;
import com.possystem.backend.common.enums.ConfirmStatus;
import com.possystem.backend.common.enums.ImportStatus;
import com.possystem.backend.common.enums.ProductStatus;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.common.observability.PosBusinessMetrics;
import com.possystem.backend.common.outbox.event.PosEventType;
import com.possystem.backend.common.outbox.service.OutboxPublisher;
import com.possystem.backend.common.util.mapper.ImportOrderMapper;
import com.possystem.backend.importorder.dto.*;
import com.possystem.backend.importorder.entity.ImportOrder;
import com.possystem.backend.importorder.entity.ImportOrderDetail;
import com.possystem.backend.importorder.repository.ImportOrderDetailRepository;
import com.possystem.backend.importorder.repository.ImportOrderRepository;
import com.possystem.backend.importorder.service.ImportOrderService;
import com.possystem.backend.importorder.service.PurchaseOrderEmailService;
import com.possystem.backend.importorder.util.ImportOrderExcelExporter;
import org.springframework.beans.factory.ObjectProvider;
import com.possystem.backend.product.entity.Product;
import com.possystem.backend.product.entity.StockMovement;
import com.possystem.backend.product.repository.ProductRepository;
import com.possystem.backend.product.repository.StockMovementRepository;
import com.possystem.backend.supplier.entity.Supplier;
import com.possystem.backend.supplier.repository.SupplierRepository;
import org.springframework.transaction.annotation.Transactional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class ImportOrderServiceImpl implements ImportOrderService {
    SupplierRepository supplierRepository;
    ProductRepository productRepository;
    ImportOrderRepository importOrderRepository;
    ImportOrderMapper importOrderMapper;
    ImportOrderDetailRepository importOrderDetailRepository;
    StockMovementRepository stockMovementRepository;
    CacheInvalidationService cacheInvalidationService;
    OutboxPublisher outboxPublisher;
    PosBusinessMetrics businessMetrics;
    ObjectProvider<PurchaseOrderEmailService> purchaseOrderEmailServiceProvider;

    private void validateDetailRequests(List<ImportOrderDetailRequest> detailRequests) {
        if (detailRequests == null || detailRequests.isEmpty()) {
            throw new IllegalArgumentException("Đơn nhập hàng phải có ít nhất một sản phẩm.");
        }
        long distinctCount = detailRequests.stream()
                .map(ImportOrderDetailRequest::getProductId)
                .distinct()
                .count();
        if (distinctCount < detailRequests.size()) {
            throw new IllegalArgumentException("Không được chọn trùng cùng một sản phẩm trong một phiếu nhập.");
        }
    }

    private void validateProductBelongsToSupplier(Product product, String supplierId) {
        if (product.getSupplier() == null || !product.getSupplier().getId().equals(supplierId)) {
            throw new AppException(ErrorCode.PRODUCT_NOT_BELONG_TO_SUPPLIER,
                    product.getName() + " không thuộc nhà cung cấp này");
        }
        if (product.getStatus() == ProductStatus.DISCONTINUED) {
            throw new IllegalStateException("Sản phẩm '" + product.getName() + "' đã ngừng kinh doanh, không thể nhập hàng.");
        }
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional
    public ImportOrderResponse createImportOrder(ImportOrderCreateRequest request) {
        validateDetailRequests(request.getImportDetails());

        try {
            Supplier supplier = supplierRepository.findById(request.getSupplierId())
                    .orElseThrow(() -> new AppException(ErrorCode.SUPPLIER_NOT_FOUND, request.getSupplierId()));

            ImportOrder order = importOrderMapper.toEntity(request);
            order.setSupplier(supplier);
            order.setImportDate(LocalDateTime.now());
            order.setImportUpdateDate(LocalDateTime.now());

            List<ImportOrderDetail> details = new ArrayList<>();
            BigDecimal totalPrice = BigDecimal.ZERO;
            int totalQuantity = 0;

            List<String> productIds = request.getImportDetails().stream()
                    .map(ImportOrderDetailRequest::getProductId)
                    .distinct()
                    .toList();
            Map<String, Product> productMap = productRepository.findAllById(productIds).stream()
                    .collect(Collectors.toMap(Product::getId, p -> p));

            for (ImportOrderDetailRequest d : request.getImportDetails()) {
                Product product = productMap.get(d.getProductId());
                if (product == null) {
                    product = productRepository.findById(d.getProductId()).orElse(null);
                }
                if (product == null) {
                    throw new AppException(ErrorCode.PRODUCT_NOT_FOUND, d.getProductId());
                }

                validateProductBelongsToSupplier(product, request.getSupplierId());

                ImportOrderDetail detail = new ImportOrderDetail();
                detail.setImportOrder(order);
                detail.setProduct(product);
                detail.setQuantity(d.getQuantity());
                detail.setReceivedQuantity(0);
                detail.setConfirmedQuantity(0);
                detail.setImportPrice(d.getImportPrice());

                totalQuantity += d.getQuantity();
                totalPrice = totalPrice.add(d.getImportPrice().multiply(BigDecimal.valueOf(d.getQuantity())));

                details.add(detail);
            }

            order.setImportDetails(details);
            order.setTotalPrice(totalPrice);
            order.setTotalQuantity(totalQuantity);
            order.setStatus(ImportStatus.DRAFT);
            order.setConfirmStatus(ConfirmStatus.UNCONFIRMED);

            ImportOrder savedOrder = importOrderRepository.save(order);

            ImportOrder fullOrder = importOrderRepository.findByIdWithDetails(savedOrder.getId())
                    .orElseThrow(() -> new AppException(ErrorCode.IMPORT_ORDER_NOT_FOUND));

            if (cacheInvalidationService != null) {
                cacheInvalidationService.evictReportCaches();
            }
            return importOrderMapper.toResponse(fullOrder);

        } catch (Exception e) {
            log.error("Unexpected error while creating import order", e);
            throw e;
        }
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional
    public ImportOrderResponse updateImportOrder(String orderId, ImportOrderUpdateRequest request) {
        validateDetailRequests(request.getImportDetails());

        ImportOrder order = importOrderRepository.findByIdWithDetails(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.IMPORT_ORDER_NOT_FOUND, orderId));

        if (order.getStatus() != ImportStatus.DRAFT) {
            throw new IllegalStateException("Chỉ được sửa đơn nhập hàng ở trạng thái DRAFT.");
        }

        order.setNote(request.getNote());
        order.setImportUpdateDate(LocalDateTime.now());

        BigDecimal totalPrice = BigDecimal.ZERO;
        int totalQuantity = 0;

        Map<String, ImportOrderDetail> detailMap = order.getImportDetails().stream()
                .collect(Collectors.toMap(d -> d.getProduct().getId(), d -> d));

        List<String> missingProductIds = request.getImportDetails().stream()
                .map(ImportOrderDetailRequest::getProductId)
                .filter(id -> !detailMap.containsKey(id))
                .distinct()
                .toList();

        Map<String, Product> missingProductMap = missingProductIds.isEmpty() ? Map.of()
                : productRepository.findAllById(missingProductIds).stream()
                        .collect(Collectors.toMap(Product::getId, p -> p));

        String orderSupplierId = order.getSupplier() != null ? order.getSupplier().getId() : null;

        for (ImportOrderDetailRequest d : request.getImportDetails()) {
            ImportOrderDetail detail = detailMap.get(d.getProductId());
            if (detail != null) {
                detail.setQuantity(d.getQuantity());
                detail.setImportPrice(d.getImportPrice());
            } else {
                Product product = missingProductMap.get(d.getProductId());
                if (product == null) {
                    product = productRepository.findById(d.getProductId()).orElse(null);
                }
                if (product == null) {
                    throw new AppException(ErrorCode.PRODUCT_NOT_FOUND, d.getProductId());
                }

                if (orderSupplierId != null) {
                    validateProductBelongsToSupplier(product, orderSupplierId);
                }

                ImportOrderDetail newDetail = new ImportOrderDetail();
                newDetail.setImportOrder(order);
                newDetail.setProduct(product);
                newDetail.setQuantity(d.getQuantity());
                newDetail.setReceivedQuantity(0);
                newDetail.setConfirmedQuantity(0);
                newDetail.setImportPrice(d.getImportPrice());
                order.getImportDetails().add(newDetail);
            }
        }

        List<String> requestProductIds = request.getImportDetails()
                .stream()
                .map(ImportOrderDetailRequest::getProductId)
                .toList();

        order.getImportDetails().removeIf(detail ->
                !requestProductIds.contains(detail.getProduct().getId())
        );

        for (ImportOrderDetail detail : order.getImportDetails()) {
            BigDecimal lineTotal = detail.getImportPrice().multiply(BigDecimal.valueOf(detail.getQuantity()));
            totalPrice = totalPrice.add(lineTotal);
            totalQuantity += detail.getQuantity();
        }

        order.setTotalPrice(totalPrice);
        order.setTotalQuantity(totalQuantity);

        ImportOrder saved = importOrderRepository.save(order);
        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictReportCaches();
        }
        return importOrderMapper.toResponse(saved);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional(readOnly = true)
    public ImportOrderStatisticResponse getStatistics(LocalDate from, LocalDate to) {
        LocalDateTime fromDateTime = from.atStartOfDay();
        LocalDateTime toDateTime = to.atTime(23, 59, 59);

        Object[] result = unwrapAggregateRow(importOrderRepository.getStatisticsBetween(fromDateTime, toDateTime));

        long totalOrders = result != null && result[0] != null ? ((Number) result[0]).longValue() : 0L;
        long totalProducts = result != null && result[1] != null ? ((Number) result[1]).longValue() : 0L;
        BigDecimal totalAmount = result != null && result[2] != null ? toBigDecimal(result[2]) : BigDecimal.ZERO;

        return new ImportOrderStatisticResponse(totalOrders, totalProducts, totalAmount);
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional(readOnly = true)
    public ImportOrderSummaryResponse getSummary() {
        long draftCount = importOrderRepository.countByStatus(ImportStatus.DRAFT);
        long autoDraftCount = importOrderRepository.countByStatusAndAutoGeneratedTrue(ImportStatus.DRAFT);
        long receivingCount = importOrderRepository.countByStatus(ImportStatus.RECEIVING);
        long partiallyImportedCount = importOrderRepository.countByStatus(ImportStatus.PARTIALLY_IMPORTED);
        long overdueCount = importOrderRepository.countOverdueImportOrders(LocalDateTime.now().minusDays(3));

        long importedCount = importOrderRepository.countByStatus(ImportStatus.IMPORTED);
        long cancelledCount = importOrderRepository.countByStatus(ImportStatus.CANCELLED);

        Object[] confirmedTotals = unwrapAggregateRow(importOrderRepository.getConfirmedTotals());
        long totalConfirmedItems = confirmedTotals != null && confirmedTotals[0] != null
                ? ((Number) confirmedTotals[0]).longValue() : 0L;
        BigDecimal totalConfirmedAmount = confirmedTotals != null && confirmedTotals[1] != null
                ? toBigDecimal(confirmedTotals[1]) : BigDecimal.ZERO;

        return ImportOrderSummaryResponse.builder()
                .totalPending(draftCount + receivingCount + partiallyImportedCount)
                .draftCount(draftCount)
                .autoDraftCount(autoDraftCount)
                .receivingCount(receivingCount)
                .partiallyImportedCount(partiallyImportedCount)
                .overdueCount(overdueCount)
                .totalConfirmed(importedCount + cancelledCount)
                .importedCount(importedCount)
                .cancelledCount(cancelledCount)
                .totalConfirmedItems(totalConfirmedItems)
                .totalConfirmedAmount(totalConfirmedAmount)
                .build();
    }

    private BigDecimal toBigDecimal(Object val) {
        if (val instanceof BigDecimal bd) {
            return bd;
        }
        if (val instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        return BigDecimal.ZERO;
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional
    public ImportOrderResponse receiveAllDetails(String orderId) {
        ImportOrder order = importOrderRepository.findByIdWithDetails(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.IMPORT_ORDER_NOT_FOUND));

        if (order.getStatus() == ImportStatus.IMPORTED) {
            throw new IllegalStateException("Đơn nhập hàng đã hoàn thành, không thể thay đổi số lượng thực nhận.");
        }
        if (order.getStatus() == ImportStatus.CANCELLED) {
            throw new IllegalStateException("Đơn nhập hàng đã bị hủy.");
        }

        for (ImportOrderDetail detail : order.getImportDetails()) {
            if (detail.getReceivedQuantity() < detail.getQuantity()) {
                detail.setReceivedQuantity(detail.getQuantity());
            }
        }

        if (order.getStatus() == ImportStatus.DRAFT && order.getTotalReceivedQuantity() > 0) {
            order.setStatus(ImportStatus.RECEIVING);
        }

        order.setImportUpdateDate(LocalDateTime.now());
        ImportOrder saved = importOrderRepository.save(order);
        return importOrderMapper.toResponse(saved);
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional
    public ImportOrderResponse confirmAndFinalize(String orderId) {
        return finalizeOrderInternal(orderId, false);
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional
    public ImportOrderResponse confirmAndFinalize(String orderId, boolean receiveAll) {
        return finalizeOrderInternal(orderId, receiveAll);
    }

    private ImportOrderResponse finalizeOrderInternal(String orderId, boolean receiveAll) {
        ImportOrder order = importOrderRepository.findByIdWithDetails(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.IMPORT_ORDER_NOT_FOUND));

        if (order.getStatus() == ImportStatus.IMPORTED) {
            throw new IllegalStateException("Đơn nhập hàng này đã hoàn thành nhập kho.");
        }
        if (order.getStatus() == ImportStatus.CANCELLED) {
            throw new IllegalStateException("Đơn nhập hàng này đã bị hủy, không thể nhập kho.");
        }

        if (receiveAll) {
            for (ImportOrderDetail detail : order.getImportDetails()) {
                if (detail.getReceivedQuantity() < detail.getQuantity()) {
                    detail.setReceivedQuantity(detail.getQuantity());
                }
            }
        }

        boolean isOverdue = order.isOverdue();
        int totalReceived = order.getTotalReceivedQuantity();

        // Quy định: Nếu đơn hàng tính từ ngày đặt đến ngày nhận quá 3 ngày:
        // - Nếu chưa nhận được gì (totalReceived == 0): Nhập là 0, coi như có đơn nhưng NCC không giao, vẫn cho xác nhận bình thường để chốt/đóng đơn.
        if (totalReceived == 0) {
            if (!isOverdue) {
                throw new IllegalStateException("Chưa có số lượng thực nhận nào được ghi nhận và đơn hàng chưa quá hạn 3 ngày.");
            }
            String overdueNote = "[Quá hạn " + order.getDaysSinceOrder() + " ngày - NCC không giao hàng]";
            if (order.getNote() == null || order.getNote().isBlank()) {
                order.setNote(overdueNote);
            } else if (!order.getNote().contains("NCC không giao hàng")) {
                order.setNote(order.getNote() + " " + overdueNote);
            }
            order.setConfirmStatus(ConfirmStatus.CONFIRMED);
            order.setStatus(ImportStatus.IMPORTED);
            order.setImportUpdateDate(LocalDateTime.now());
            ImportOrderResponse res = importOrderMapper.toResponse(importOrderRepository.save(order));
            if (cacheInvalidationService != null) {
                cacheInvalidationService.evictAfterImportFinalized();
            }
            return res;
        }

        boolean hasNewStockDelta = false;

        // Cập nhật tồn kho và giá vốn bình quân gia quyền qua domain method trên Product
        for (ImportOrderDetail detail : order.getImportDetails()) {
            int received = detail.getReceivedQuantity();
            int confirmed = detail.getConfirmedQuantity();
            int delta = received - confirmed;

            if (delta > 0) {
                hasNewStockDelta = true;
                Product product = detail.getProduct();
                int beforeStock = product.getStock();
                product.updateMovingAverageCost(delta, detail.getImportPrice());
                detail.setConfirmedQuantity(received);
                productRepository.save(product);

                if (stockMovementRepository != null) {
                    StockMovement movement = StockMovement.builder()
                            .product(product)
                            .movementType("IMPORT")
                            .referenceId(order.getId())
                            .quantityBefore(beforeStock)
                            .quantityChange(delta)
                            .quantityAfter(product.getStock())
                            .note("Nhập kho hàng từ NCC - Đơn nhập " + order.getId())
                            .build();
                    stockMovementRepository.save(movement);
                }

                if (outboxPublisher != null) {
                    Map<String, Object> invPayload = new java.util.LinkedHashMap<>();
                    invPayload.put("productId", product.getId());
                    invPayload.put("productCode", product.getProductCode());
                    invPayload.put("productName", product.getName());
                    invPayload.put("movementType", "IMPORT");
                    invPayload.put("beforeStock", beforeStock);
                    invPayload.put("quantityChange", delta);
                    invPayload.put("afterStock", product.getStock());
                    invPayload.put("referenceId", order.getId());
                    outboxPublisher.publishInCurrentTransaction(
                            "INVENTORY",
                            product.getId(),
                            PosEventType.INVENTORY_UPDATED,
                            "product:" + product.getId(),
                            order.getId(),
                            invPayload);
                }
                if (businessMetrics != null) {
                    businessMetrics.recordInventoryAdjustment("IMPORT", delta);
                }
            }
        }

        if (!hasNewStockDelta && !isOverdue) {
            throw new IllegalStateException("Chưa có số lượng thực nhận mới để nhập kho. Vui lòng cập nhật SL thực nhận hoặc đợi quá hạn để chốt thiếu.");
        }

        order.setConfirmStatus(ConfirmStatus.CONFIRMED);

        if (isOverdue && totalReceived < order.getTotalQuantity()) {
            String overdueNote = "[Quá hạn " + order.getDaysSinceOrder() + " ngày - Chốt nhận một phần, phần thiếu NCC không giao]";
            if (order.getNote() == null || order.getNote().isBlank()) {
                order.setNote(overdueNote);
            } else if (!order.getNote().contains("Quá hạn")) {
                order.setNote(order.getNote() + " " + overdueNote);
            }
            order.setStatus(ImportStatus.IMPORTED);
        } else if (totalReceived >= order.getTotalQuantity()) {
            order.setStatus(ImportStatus.IMPORTED);
        } else {
            order.setStatus(ImportStatus.PARTIALLY_IMPORTED);
        }

        order.setImportUpdateDate(LocalDateTime.now());
        ImportOrderResponse res = importOrderMapper.toResponse(importOrderRepository.save(order));
        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictAfterImportFinalized();
        }
        return res;
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    public ImportOrderResponse cancelImportOrder(String orderId) {
        ImportOrder order = importOrderRepository.findByIdWithDetails(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.IMPORT_ORDER_NOT_FOUND));

        if (order.getStatus() == ImportStatus.IMPORTED) {
            throw new IllegalStateException("Không thể hủy đơn hàng đã hoàn thành nhập kho.");
        }
        if (order.getStatus() == ImportStatus.PARTIALLY_IMPORTED) {
            throw new IllegalStateException("Đơn hàng đã nhập kho một phần, không thể hủy hoàn toàn.");
        }

        order.setStatus(ImportStatus.CANCELLED);
        order.setImportUpdateDate(LocalDateTime.now());
        ImportOrderResponse res = importOrderMapper.toResponse(importOrderRepository.save(order));
        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictAfterImportFinalized();
        }
        return res;
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional(readOnly = true)
    public Page<ImportOrderResponse> getImportOrders(
            String scope,
            String status,
            String sortByImportDate,
            String supplierName,
            LocalDate fromDate,
            LocalDate toDate,
            int page,
            int size) {

        ImportStatus importStatus = null;
        if (status != null && !status.trim().isEmpty()) {
            try {
                importStatus = ImportStatus.fromString(status);
            } catch (Exception ignored) {}
        }

        LocalDateTime fromDateTime = fromDate != null ? fromDate.atStartOfDay() : null;
        LocalDateTime toDateTime = toDate != null ? toDate.atTime(23, 59, 59) : null;

        Sort sort = Sort.by("importDate");
        sort = "ASC".equalsIgnoreCase(sortByImportDate) ? sort.ascending() : sort.descending();

        Pageable pageable = PageRequest.of(page, size, sort);

        Page<ImportOrder> ordersPage = importOrderRepository.filterImportOrders(
                scope != null && !scope.trim().isEmpty() ? scope.trim().toUpperCase() : null,
                importStatus,
                supplierName != null && !supplierName.trim().isEmpty() ? supplierName.trim() : null,
                fromDateTime,
                toDateTime,
                pageable
        );

        return ordersPage.map(importOrderMapper::toResponse);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional(readOnly = true)
    public ImportOrderResponse getById(String id) {
        ImportOrder order = importOrderRepository.findByIdWithDetails(id)
                .orElseThrow(() -> new AppException(ErrorCode.IMPORT_ORDER_NOT_FOUND));
        return importOrderMapper.toResponse(order);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional
    public void deleteImportOrder(String orderId) {
        ImportOrder order = importOrderRepository.findByIdWithDetails(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.IMPORT_ORDER_NOT_FOUND));

        if (order.getStatus() == ImportStatus.IMPORTED || order.getStatus() == ImportStatus.PARTIALLY_IMPORTED) {
            throw new IllegalStateException("Không thể xóa đơn đã nhập kho.");
        }

        importOrderRepository.delete(order);
        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictReportCaches();
        }
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional(readOnly = true)
    public Page<ImportOrderDetailResponse> getImportOrderDetails(
            String orderId,
            int page,
            int size) {

        Pageable pageable = PageRequest.of(page, size);

        if (!importOrderRepository.existsById(orderId)) {
            throw new AppException(ErrorCode.IMPORT_ORDER_NOT_FOUND);
        }

        return importOrderDetailRepository
                .findByImportOrderId(orderId, pageable)
                .map(importOrderMapper::toDetailResponse);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional(readOnly = true)
    public ImportOrderDetailResponse getImportOrderDetail(
            String orderId,
            String detailId) {

        ImportOrderDetail detail =
                importOrderDetailRepository
                        .findByIdAndImportOrderId(detailId, orderId)
                        .orElseThrow(() ->
                                new AppException(ErrorCode.IMPORT_ORDER_DETAIL_NOT_FOUND));

        return importOrderMapper.toDetailResponse(detail);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional
    public ImportOrderResponse approveAndSendImportOrder(String orderId, boolean sendEmail) {
        ImportOrder order = importOrderRepository.findByIdWithDetails(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.IMPORT_ORDER_NOT_FOUND));

        if (order.getStatus() != ImportStatus.DRAFT) {
            throw new IllegalStateException("Chỉ có thể duyệt gửi đơn nhập hàng đang ở trạng thái Nháp (DRAFT).");
        }
        if (order.getImportDetails() == null || order.getImportDetails().isEmpty()) {
            throw new IllegalStateException("Đơn nhập hàng không có sản phẩm nào để duyệt đặt hàng.");
        }

        if (sendEmail) {
            PurchaseOrderEmailService emailService = purchaseOrderEmailServiceProvider != null
                    ? purchaseOrderEmailServiceProvider.getIfAvailable()
                    : null;
            if (emailService == null) {
                throw new IllegalStateException("Dịch vụ gửi email đặt hàng chưa sẵn sàng.");
            }
            emailService.sendPurchaseOrderEmail(order);
            order.setSupplierSentAt(LocalDateTime.now());
            order.setSupplierSentTo(order.getSupplier() != null ? order.getSupplier().getEmail() : null);
        }

        order.setStatus(ImportStatus.RECEIVING);
        order.setImportUpdateDate(LocalDateTime.now());
        ImportOrder saved = importOrderRepository.save(order);
        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictReportCaches();
        }
        return importOrderMapper.toResponse(saved);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional(readOnly = true)
    public ByteArrayInputStream exportPurchaseOrderToExcel(String orderId) {
        ImportOrder order = importOrderRepository.findByIdWithDetails(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.IMPORT_ORDER_NOT_FOUND));
        return ImportOrderExcelExporter.exportSinglePurchaseOrderToExcel(order);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @Transactional(readOnly = true)
    public ByteArrayInputStream exportImportOrdersToExcel(String scope) {
        List<ImportOrder> orders;
        if ("CONFIRMED".equalsIgnoreCase(scope)) {
            orders = importOrderRepository.findByStatusIn(List.of(ImportStatus.IMPORTED, ImportStatus.CANCELLED));
        } else if ("PENDING".equalsIgnoreCase(scope)) {
            orders = importOrderRepository.findByStatusIn(List.of(ImportStatus.DRAFT, ImportStatus.RECEIVING, ImportStatus.PARTIALLY_IMPORTED));
        } else {
            orders = importOrderRepository.findAllForExport();
        }
        return ImportOrderExcelExporter.exportToExcel(orders);
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    public ImportOrderResponse receiveImportOrderDetail(
            String orderId,
            String detailId,
            int receivedQuantity) {

        ImportOrder order = importOrderRepository.findByIdWithDetails(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.IMPORT_ORDER_NOT_FOUND));

        if (order.getStatus() == ImportStatus.IMPORTED) {
            throw new IllegalStateException("Đơn nhập hàng đã hoàn thành, không thể thay đổi số lượng thực nhận.");
        }
        if (order.getStatus() == ImportStatus.CANCELLED) {
            throw new IllegalStateException("Đơn nhập hàng đã bị hủy.");
        }

        ImportOrderDetail detail = order.getImportDetails().stream()
                .filter(d -> d.getId().equals(detailId))
                .findFirst()
                .orElseThrow(() -> new AppException(ErrorCode.IMPORT_ORDER_DETAIL_NOT_FOUND));

        if (receivedQuantity < 0) {
            throw new IllegalArgumentException("Số lượng nhận không được là số âm.");
        }
        if (receivedQuantity < detail.getConfirmedQuantity()) {
            throw new IllegalArgumentException(
                    "Số lượng thực nhận không được nhỏ hơn số lượng đã nhập kho (" + detail.getConfirmedQuantity() + ").");
        }
        if (receivedQuantity > detail.getQuantity()) {
            throw new IllegalArgumentException("Số lượng nhận vượt quá số lượng đặt hàng.");
        }

        detail.setReceivedQuantity(receivedQuantity);

        // Chuyển trạng thái sang RECEIVING nếu đang là DRAFT và đã có số lượng nhận > 0
        if (order.getStatus() == ImportStatus.DRAFT && receivedQuantity > 0) {
            order.setStatus(ImportStatus.RECEIVING);
        }

        order.setImportUpdateDate(LocalDateTime.now());
        ImportOrder saved = importOrderRepository.save(order);

        return importOrderMapper.toResponse(saved);
    }

    private Object[] unwrapAggregateRow(Object raw) {
        if (raw instanceof Object[] arr) {
            return arr;
        }
        if (raw instanceof List<?> list && !list.isEmpty()) {
            Object first = list.get(0);
            if (first instanceof Object[] arr) {
                return arr;
            }
        }
        return null;
    }
}
