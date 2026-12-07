package com.possystem.backend.importorder.service.impl;

import com.possystem.backend.common.cache.CacheInvalidationService;
import com.possystem.backend.common.enums.ConfirmStatus;
import com.possystem.backend.common.enums.ImportStatus;
import com.possystem.backend.common.util.mapper.ImportOrderMapper;
import com.possystem.backend.importorder.dto.AutoReorderRunResponse;
import com.possystem.backend.importorder.dto.AutoReorderSuggestionResponse;
import com.possystem.backend.importorder.dto.ImportOrderResponse;
import com.possystem.backend.importorder.entity.ImportOrder;
import com.possystem.backend.importorder.entity.ImportOrderDetail;
import com.possystem.backend.importorder.repository.ImportOrderDetailRepository;
import com.possystem.backend.importorder.repository.ImportOrderRepository;
import com.possystem.backend.importorder.service.AutoReorderService;
import com.possystem.backend.notification.service.RealtimeNotificationService;
import com.possystem.backend.product.entity.Product;
import com.possystem.backend.product.repository.ProductRepository;
import com.possystem.backend.supplier.entity.Supplier;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class AutoReorderServiceImpl implements AutoReorderService {

    ProductRepository productRepository;
    ImportOrderRepository importOrderRepository;
    ImportOrderDetailRepository importOrderDetailRepository;
    ImportOrderMapper importOrderMapper;
    CacheInvalidationService cacheInvalidationService;
    RealtimeNotificationService realtimeNotificationService;
    ObjectProvider<TransactionTemplate> transactionTemplateProvider;

    // Serializes concurrent scheduler / outbox triggers to avoid creating duplicate supplier drafts
    ReentrantLock reorderExecutionLock = new ReentrantLock();

    @Override
    @Transactional(readOnly = true)
    public List<AutoReorderSuggestionResponse> previewAutoReorderSuggestions() {
        List<Product> eligibleProducts = productRepository.findAutoReorderEligibleProducts();
        Map<String, Integer> pendingMap = loadPendingIncomingMap();
        Set<String> protectedIds = loadProtectedProductIds();
        return collectSuggestions(eligibleProducts, pendingMap, protectedIds);
    }

    @Override
    public AutoReorderRunResponse executeAutoReorderForAll(boolean triggerNotification) {
        return runSynchronized(null, triggerNotification);
    }

    @Override
    public AutoReorderRunResponse executeAutoReorderForProduct(String productId) {
        if (productId == null || productId.isBlank()) {
            return emptyRunResponse(0);
        }
        return runSynchronized(productId, true);
    }

    private AutoReorderRunResponse runSynchronized(String targetProductId, boolean triggerNotification) {
        reorderExecutionLock.lock();
        try {
            TransactionTemplate txTemplate = transactionTemplateProvider != null
                    ? transactionTemplateProvider.getIfAvailable()
                    : null;
            if (txTemplate != null) {
                return txTemplate.execute(status -> executeInternal(targetProductId, triggerNotification));
            }
            return executeInternal(targetProductId, triggerNotification);
        } finally {
            reorderExecutionLock.unlock();
        }
    }

    protected AutoReorderRunResponse executeInternal(String targetProductId, boolean triggerNotification) {
        List<Product> candidates = loadCandidateProducts(targetProductId);
        if (candidates.isEmpty()) {
            return emptyRunResponse(0);
        }

        Map<String, Integer> pendingMap = loadPendingIncomingMap();
        Set<String> protectedIds = loadProtectedProductIds();
        List<AutoReorderSuggestionResponse> suggestions = collectSuggestions(candidates, pendingMap, protectedIds);
        if (suggestions.isEmpty()) {
            return emptyRunResponse(candidates.size());
        }

        Map<String, Product> productsById = candidates.stream()
                .collect(Collectors.toMap(Product::getId, p -> p, (a, b) -> a));

        Map<String, List<AutoReorderSuggestionResponse>> groupedBySupplier = new LinkedHashMap<>();
        for (AutoReorderSuggestionResponse s : suggestions) {
            if (s.getSupplierId() == null) continue;
            groupedBySupplier.computeIfAbsent(s.getSupplierId(), k -> new ArrayList<>()).add(s);
        }

        int createdCount = 0;
        int updatedCount = 0;
        List<ImportOrderResponse> affectedOrders = new ArrayList<>();

        for (Map.Entry<String, List<AutoReorderSuggestionResponse>> entry : groupedBySupplier.entrySet()) {
            String supplierId = entry.getKey();
            List<AutoReorderSuggestionResponse> supplierItems = entry.getValue();
            Supplier supplier = productsById.get(supplierItems.get(0).getProductId()).getSupplier();

            List<ImportOrder> existingDrafts = importOrderRepository
                    .findBySupplier_IdAndStatusAndAutoGeneratedTrue(supplierId, ImportStatus.DRAFT);

            ImportOrder targetOrder;
            boolean isNewOrder = existingDrafts == null || existingDrafts.isEmpty();
            if (isNewOrder) {
                String dateLabel = LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
                targetOrder = ImportOrder.builder()
                        .supplier(supplier)
                        .importDate(LocalDateTime.now())
                        .importUpdateDate(LocalDateTime.now())
                        .status(ImportStatus.DRAFT)
                        .confirmStatus(ConfirmStatus.UNCONFIRMED)
                        .autoGenerated(true)
                        .note("Đơn đề xuất tự động ngày " + dateLabel + " (chờ quản lý kiểm tra & duyệt)")
                        .importDetails(new ArrayList<>())
                        .build();
                createdCount++;
            } else {
                targetOrder = existingDrafts.get(0);
                if (targetOrder.getImportDetails() == null) {
                    targetOrder.setImportDetails(new ArrayList<>());
                }
                targetOrder.setImportUpdateDate(LocalDateTime.now());
                updatedCount++;
            }

            Map<String, ImportOrderDetail> detailByProduct = targetOrder.getImportDetails().stream()
                    .filter(d -> d.getProduct() != null && d.getProduct().getId() != null)
                    .collect(Collectors.toMap(d -> d.getProduct().getId(), d -> d, (a, b) -> a));

            for (AutoReorderSuggestionResponse item : supplierItems) {
                Product product = productsById.get(item.getProductId());
                if (product == null || detailByProduct.containsKey(product.getId())) {
                    // Never overwrite or inflate quantities already sitting in a DRAFT awaiting manager review
                    continue;
                }

                ImportOrderDetail newDetail = ImportOrderDetail.builder()
                        .importOrder(targetOrder)
                        .product(product)
                        .quantity(item.getSuggestedQuantity())
                        .receivedQuantity(0)
                        .confirmedQuantity(0)
                        .importPrice(item.getEstimatedUnitCost())
                        .build();
                targetOrder.getImportDetails().add(newDetail);
                detailByProduct.put(product.getId(), newDetail);
            }

            recalculateOrderTotals(targetOrder);
            ImportOrder saved = importOrderRepository.save(targetOrder);
            affectedOrders.add(importOrderMapper.toResponse(saved));
        }

        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictReportCaches();
        }
        if (triggerNotification && realtimeNotificationService != null && (createdCount > 0 || updatedCount > 0)) {
            realtimeNotificationService.broadcastAutoReorderAlert(createdCount, updatedCount, suggestions.size());
        }

        log.info("Auto-reorder executed: checked={}, triggered={}, createdOrders={}, updatedOrders={}",
                candidates.size(), suggestions.size(), createdCount, updatedCount);

        return AutoReorderRunResponse.builder()
                .checkedProductsCount(candidates.size())
                .triggeredProductsCount(suggestions.size())
                .createdOrdersCount(createdCount)
                .updatedOrdersCount(updatedCount)
                .orders(affectedOrders)
                .suggestions(suggestions)
                .build();
    }

    private List<Product> loadCandidateProducts(String targetProductId) {
        if (targetProductId != null) {
            return productRepository.findById(targetProductId)
                    .filter(Product::isAutoReorderActive)
                    .map(List::of)
                    .orElse(List.of());
        }
        return productRepository.findAutoReorderEligibleProducts();
    }

    private Map<String, Integer> loadPendingIncomingMap() {
        List<Object[]> rows = importOrderDetailRepository.findAllPendingIncomingQuantities();
        if (rows == null || rows.isEmpty()) {
            return Map.of();
        }
        Map<String, Integer> map = new HashMap<>();
        for (Object[] row : rows) {
            if (row == null || row.length < 2 || row[0] == null) continue;
            String productId = String.valueOf(row[0]);
            int pendingQty = row[1] instanceof Number n ? Math.max(0, n.intValue()) : 0;
            map.put(productId, pendingQty);
        }
        return map;
    }

    private Set<String> loadProtectedProductIds() {
        Set<String> protectedIds = new HashSet<>();
        List<String> inOpenDrafts = importOrderDetailRepository.findProductIdsInOpenDrafts();
        if (inOpenDrafts != null) {
            protectedIds.addAll(inOpenDrafts);
        }
        List<String> orderedToday = importOrderDetailRepository.findProductIdsOrderedSince(LocalDate.now().atStartOfDay());
        if (orderedToday != null) {
            protectedIds.addAll(orderedToday);
        }
        return protectedIds;
    }

    private List<AutoReorderSuggestionResponse> collectSuggestions(
            List<Product> products,
            Map<String, Integer> pendingMap,
            Set<String> protectedIds) {
        if (products == null || products.isEmpty()) {
            return List.of();
        }
        List<AutoReorderSuggestionResponse> suggestions = new ArrayList<>();
        for (Product product : products) {
            if (product == null || !product.isAutoReorderActive()) {
                continue;
            }
            if (protectedIds != null && protectedIds.contains(product.getId())) {
                continue;
            }
            int pendingIncoming = pendingMap.getOrDefault(product.getId(), 0);
            AutoReorderSuggestionResponse suggestion = buildSuggestion(product, pendingIncoming);
            if (suggestion != null) {
                suggestions.add(suggestion);
            }
        }
        return suggestions;
    }

    static AutoReorderSuggestionResponse buildSuggestion(Product product, int pendingIncoming) {
        int currentStock = product.getStock();
        int minStock = product.getEffectiveMinStock();
        int targetStock = product.getEffectiveTargetStock();
        int packSize = product.getEffectivePackSize();
        int effectiveStock = currentStock + Math.max(0, pendingIncoming);

        if (effectiveStock > minStock) {
            return null;
        }

        int rawDeficit = targetStock - effectiveStock;
        if (rawDeficit <= 0) {
            rawDeficit = packSize;
        }
        int suggestedQty = ((rawDeficit + packSize - 1) / packSize) * packSize;
        suggestedQty = Math.max(packSize, suggestedQty);

        BigDecimal unitCost = product.getCost() != null ? product.getCost() : BigDecimal.ZERO;
        BigDecimal totalCost = unitCost.multiply(BigDecimal.valueOf(suggestedQty));
        Supplier supplier = product.getSupplier();

        return AutoReorderSuggestionResponse.builder()
                .productId(product.getId())
                .productCode(product.getProductCode())
                .productName(product.getName())
                .unit(product.getUnit())
                .supplierId(supplier != null ? supplier.getId() : null)
                .supplierName(supplier != null ? supplier.getName() : null)
                .supplierEmail(supplier != null ? supplier.getEmail() : null)
                .currentStock(currentStock)
                .pendingIncomingStock(pendingIncoming)
                .effectiveStock(effectiveStock)
                .minStock(minStock)
                .targetStock(targetStock)
                .packSize(packSize)
                .suggestedQuantity(suggestedQty)
                .estimatedUnitCost(unitCost)
                .estimatedTotalCost(totalCost)
                .build();
    }

    private void recalculateOrderTotals(ImportOrder order) {
        int totalQty = 0;
        BigDecimal totalPrice = BigDecimal.ZERO;
        for (ImportOrderDetail detail : order.getImportDetails()) {
            int qty = Math.max(0, detail.getQuantity());
            BigDecimal price = detail.getImportPrice() != null ? detail.getImportPrice() : BigDecimal.ZERO;
            totalQty += qty;
            totalPrice = totalPrice.add(price.multiply(BigDecimal.valueOf(qty)));
        }
        order.setTotalQuantity(totalQty);
        order.setTotalPrice(totalPrice);
    }

    private AutoReorderRunResponse emptyRunResponse(int checkedCount) {
        return AutoReorderRunResponse.builder()
                .checkedProductsCount(checkedCount)
                .triggeredProductsCount(0)
                .createdOrdersCount(0)
                .updatedOrdersCount(0)
                .orders(List.of())
                .suggestions(List.of())
                .build();
    }
}
