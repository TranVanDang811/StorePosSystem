package com.possystem.backend.product.service.impl;

import com.possystem.backend.category.entity.Category;
import com.possystem.backend.category.repository.CategoryRepository;
import com.possystem.backend.category.service.CategoryService;
import com.possystem.backend.common.cache.CacheInvalidationService;
import com.possystem.backend.common.cache.CacheNames;
import com.possystem.backend.common.cache.CachedPage;
import com.possystem.backend.common.cache.PosCacheService;
import com.possystem.backend.common.enums.ProductStatus;
import com.possystem.backend.common.enums.ProductType;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.common.observability.PosBusinessMetrics;
import com.possystem.backend.common.outbox.event.PosEventType;
import com.possystem.backend.common.outbox.service.OutboxPublisher;
import com.possystem.backend.common.response.CloudinaryUploadResult;
import com.possystem.backend.common.service.CloudinaryService;
import com.possystem.backend.common.util.mapper.ProductMapper;
import com.possystem.backend.importorder.repository.ImportOrderDetailRepository;
import com.possystem.backend.order.repository.OrderDetailRepository;
import com.possystem.backend.product.dto.AutoReorderSettingsRequest;
import com.possystem.backend.product.dto.ProductFilterRequest;
import com.possystem.backend.product.dto.ProductRecipeItemRequest;
import com.possystem.backend.product.dto.ProductRecipeItemResponse;
import com.possystem.backend.product.dto.ProductRecipeUpdateRequest;
import com.possystem.backend.product.dto.ProductRequest;
import com.possystem.backend.product.dto.ProductResponse;
import com.possystem.backend.product.entity.Product;
import com.possystem.backend.product.entity.ProductRecipe;
import com.possystem.backend.product.entity.StockMovement;
import com.possystem.backend.product.repository.ProductRecipeRepository;
import com.possystem.backend.product.repository.ProductRepository;
import com.possystem.backend.product.repository.StockMovementRepository;
import com.possystem.backend.product.service.ProductService;
import com.possystem.backend.supplier.entity.Supplier;
import com.possystem.backend.supplier.repository.SupplierRepository;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class ProductServiceImpl implements ProductService {

    CategoryRepository categoryRepository;
    CategoryService categoryService;
    SupplierRepository supplierRepository;
    ProductRepository productRepository;
    CloudinaryService cloudinaryService;
    ProductMapper productMapper;
    OrderDetailRepository orderDetailRepository;
    ImportOrderDetailRepository importOrderDetailRepository;
    PosCacheService posCacheService;
    CacheInvalidationService cacheInvalidationService;
    StockMovementRepository stockMovementRepository;
    OutboxPublisher outboxPublisher;
    PosBusinessMetrics businessMetrics;
    @lombok.experimental.NonFinal
    @Autowired(required = false)
    ProductRecipeRepository productRecipeRepository;

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public ProductResponse create(ProductRequest request, MultipartFile file) {
        Category category = categoryRepository.findByName(request.getCategoryName())
                .orElseThrow(() -> new AppException(ErrorCode.CATEGORY_NOT_FOUND,
                        "Category not found: " + request.getCategoryName()));

        String finalCode;
        if (request.getProductCode() == null || request.getProductCode().isBlank()) {
            finalCode = generateNextProductCode(category.getName());
        } else {
            finalCode = validateProductCodeForCategory(request.getProductCode(), category, null);
        }

        Product product = productMapper.toProduct(request);
        product.setProductCode(finalCode);
        product.setCategory(category);

        ProductType effectiveType = resolveProductType(request.getProductType(), category, null);
        product.setProductType(effectiveType);
        applyUnitConversion(product, request);

        if (request.getStock() != null) {
            product.setStock(request.getStock().intValue());
        }

        applyReorderSettings(product, request);
        if (effectiveType == ProductType.PREPARED) {
            product.setAutoReorderEnabled(false);
            if (product.getStatus() == null || product.getStatus() == ProductStatus.OUT_OF_STOCK) {
                product.setStatus(ProductStatus.ACTIVE);
            }
        } else if (product.getStock() <= 0) {
            product.setStatus(ProductStatus.OUT_OF_STOCK);
        } else if (product.getStatus() == null) {
            product.setStatus(ProductStatus.ACTIVE);
        }

        Supplier supplier = supplierRepository.findByName(request.getSupplierName())
                .orElseThrow(() -> new AppException(ErrorCode.SUPPLIER_NOT_FOUND,
                        "Supplier not found: " + request.getSupplierName()));
        product.setSupplier(supplier);

        if (file != null && !file.isEmpty()) {
            CloudinaryUploadResult result = cloudinaryService.uploadImage(file);
            product.setImageUrl(result.getUrl());
        }

        product = productRepository.save(product);
        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictProductCaches();
        }
        return enrichSingle(productMapper.toProductResponse(product));
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public ProductResponse update(String productId, ProductRequest request, MultipartFile file) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_NOT_FOUND));

        Category targetCategory = product.getCategory();
        if (request.getCategoryName() != null && !request.getCategoryName().isBlank()) {
            targetCategory = categoryRepository.findByName(request.getCategoryName().trim())
                    .orElseThrow(() -> new AppException(ErrorCode.CATEGORY_NOT_FOUND,
                            "Category not found: " + request.getCategoryName()));
            product.setCategory(targetCategory);
        }

        if (request.getProductCode() != null && !request.getProductCode().isBlank()) {
            String newCode = validateProductCodeForCategory(request.getProductCode(), targetCategory,
                    product.getProductCode());
            product.setProductCode(newCode);
        } else if (targetCategory != null) {
            String expectedPrefix = categoryService.getEffectivePrefix(targetCategory);
            if (product.getProductCode() == null || !product.getProductCode().startsWith(expectedPrefix)) {
                product.setProductCode(generateNextProductCode(targetCategory.getName()));
            }
        }

        if (request.getName() != null && !request.getName().isBlank()) {
            product.setName(request.getName().trim());
        }

        if (request.getPrice() != null) {
            product.setPrice(request.getPrice());
        }

        if (request.getCost() != null) {
            product.setCost(request.getCost());
        }

        if (request.getUnit() != null && !request.getUnit().isBlank()) {
            product.setUnit(request.getUnit().trim());
        }

        ProductType effectiveType = resolveProductType(request.getProductType(), targetCategory,
                product.getProductType());
        product.setProductType(effectiveType);
        applyUnitConversion(product, request);

        int beforeStock = product.getStock();
        boolean stockAdjusted = false;
        if (request.getStock() != null) {
            int newStock = request.getStock().intValue();
            stockAdjusted = (newStock != beforeStock);
            product.setStock(newStock);
            product.setFractionalUsed(BigDecimal.ZERO);
            if (effectiveType != ProductType.PREPARED) {
                if (newStock <= 0 && product.getStatus() == ProductStatus.ACTIVE) {
                    product.setStatus(ProductStatus.OUT_OF_STOCK);
                } else if (newStock > 0 && product.getStatus() == ProductStatus.OUT_OF_STOCK) {
                    product.setStatus(ProductStatus.ACTIVE);
                }
            }
        }

        if (request.getSupplierName() != null && !request.getSupplierName().isBlank()) {
            Supplier supplier = supplierRepository.findByName(request.getSupplierName().trim())
                    .orElseThrow(() -> new AppException(ErrorCode.SUPPLIER_NOT_FOUND,
                            "Supplier not found: " + request.getSupplierName()));
            product.setSupplier(supplier);
        }

        if (request.getStatus() != null) {
            if (effectiveType != ProductType.PREPARED
                    && request.getStatus() == ProductStatus.ACTIVE
                    && product.getStock() <= 0) {
                throw new AppException(ErrorCode.PRODUCT_OUT_OF_STOCK);
            }
            product.setStatus(request.getStatus());
        }

        applyReorderSettings(product, request);
        if (effectiveType == ProductType.PREPARED) {
            product.setAutoReorderEnabled(false);
        }

        if (file != null && !file.isEmpty()) {
            CloudinaryUploadResult result = cloudinaryService.uploadImage(file);
            product.setImageUrl(result.getUrl());
        }

        product = productRepository.save(product);
        if (stockAdjusted) {
            int delta = product.getStock() - beforeStock;
            if (stockMovementRepository != null) {
                stockMovementRepository.save(StockMovement.builder()
                        .product(product)
                        .movementType("ADJUSTMENT")
                        .referenceId(product.getId())
                        .quantityBefore(beforeStock)
                        .quantityChange(delta)
                        .quantityAfter(product.getStock())
                        .note("Cập nhật tồn kho sản phẩm " + product.getProductCode())
                        .build());
            }
            if (outboxPublisher != null) {
                Map<String, Object> invPayload = new LinkedHashMap<>();
                invPayload.put("productId", product.getId());
                invPayload.put("productCode", product.getProductCode());
                invPayload.put("productName", product.getName());
                invPayload.put("movementType", "ADJUSTMENT");
                invPayload.put("beforeStock", beforeStock);
                invPayload.put("quantityChange", delta);
                invPayload.put("afterStock", product.getStock());
                invPayload.put("referenceId", product.getId());
                outboxPublisher.publishInCurrentTransaction(
                        "INVENTORY",
                        product.getId(),
                        PosEventType.INVENTORY_UPDATED,
                        "product:" + product.getId(),
                        product.getId(),
                        invPayload);
            }
            if (businessMetrics != null) {
                businessMetrics.recordInventoryAdjustment("ADJUSTMENT", delta);
            }
        }
        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictProductCaches();
        }
        return enrichSingle(productMapper.toProductResponse(product));
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    public ProductResponse updateAutoReorderSettings(String productId, AutoReorderSettingsRequest request) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_NOT_FOUND));

        if (product.getProductType() == ProductType.PREPARED) {
            throw new AppException(ErrorCode.INVALID_REQUEST,
                    "Món chế biến tự động trừ kho & đặt hàng theo nguyên liệu trong công thức, không cấu hình Min/Target trực tiếp.");
        }

        applyReorderSettings(
                product,
                request != null ? request.getAutoReorderEnabled() : null,
                request != null ? request.getMinStock() : null,
                request != null ? request.getTargetStock() : null,
                request != null ? request.getPackSize() : null);

        product = productRepository.save(product);
        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictProductCaches();
        }
        return enrichSingle(productMapper.toProductResponse(product));
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    public List<ProductRecipeItemResponse> getProductRecipes(String productId) {
        if (!productRepository.existsById(productId)) {
            throw new AppException(ErrorCode.PRODUCT_NOT_FOUND);
        }
        if (productRecipeRepository == null) {
            return List.of();
        }
        return productRecipeRepository.findByProduct_Id(productId).stream()
                .map(this::toRecipeItemResponse)
                .toList();
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public ProductResponse updateProductRecipes(String productId, ProductRecipeUpdateRequest request) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_NOT_FOUND));

        if (product.getProductType() == ProductType.INGREDIENT
                || (product.getCategory() != null
                        && categoryService.isIngredientCategory(product.getCategory().getName()))) {
            throw new AppException(ErrorCode.INVALID_REQUEST,
                    "Nguyên liệu thô không thể tự gắn công thức pha chế.");
        }

        List<ProductRecipeItemRequest> rawItems = request != null && request.getItems() != null
                ? request.getItems()
                : List.of();

        Map<String, ProductRecipeItemRequest> mergedByIngredient = new LinkedHashMap<>();
        for (ProductRecipeItemRequest item : rawItems) {
            if (item == null || item.getIngredientId() == null || item.getIngredientId().isBlank()) {
                continue;
            }
            String ingId = item.getIngredientId().trim();
            if (ingId.equals(productId)) {
                throw new AppException(ErrorCode.INVALID_REQUEST,
                        "Sản phẩm không thể tự làm nguyên liệu cho chính nó.");
            }
            if (item.getQuantityRequired() == null || item.getQuantityRequired().compareTo(BigDecimal.ZERO) <= 0) {
                throw new AppException(ErrorCode.INVALID_REQUEST, "Định lượng nguyên liệu phải lớn hơn 0.");
            }
            mergedByIngredient.merge(ingId, item, (existing, incoming) -> ProductRecipeItemRequest.builder()
                    .ingredientId(ingId)
                    .quantityRequired(existing.getQuantityRequired().add(incoming.getQuantityRequired()))
                    .unit(existing.getUnit() != null ? existing.getUnit() : incoming.getUnit())
                    .build());
        }

        if (productRecipeRepository != null) {
            productRecipeRepository.deleteByProduct_Id(productId);
            productRecipeRepository.flush();

            List<ProductRecipe> toSave = new ArrayList<>();
            for (ProductRecipeItemRequest itemReq : mergedByIngredient.values()) {
                Product ingredient = productRepository.findById(itemReq.getIngredientId())
                        .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_NOT_FOUND,
                                "Không tìm thấy nguyên liệu ID: " + itemReq.getIngredientId()));
                boolean isIngredient = ingredient.getProductType() == ProductType.INGREDIENT
                        || (ingredient.getCategory() != null
                                && categoryService.isIngredientCategory(ingredient.getCategory().getName()));
                if (!isIngredient) {
                    throw new AppException(ErrorCode.INVALID_REQUEST,
                            "Sản phẩm '" + ingredient.getName() + "' chưa thuộc nhóm Nguyên liệu (INGREDIENT).");
                }
                String resolvedUnit = (itemReq.getUnit() != null && !itemReq.getUnit().isBlank())
                        ? itemReq.getUnit().trim()
                        : ingredient.getEffectiveRecipeUnit();
                toSave.add(ProductRecipe.builder()
                        .product(product)
                        .ingredient(ingredient)
                        .quantityRequired(itemReq.getQuantityRequired().setScale(3, RoundingMode.HALF_UP))
                        .unit(resolvedUnit)
                        .build());
            }
            if (!toSave.isEmpty()) {
                productRecipeRepository.saveAll(toSave);
                product.setProductType(ProductType.PREPARED);
                product.setAutoReorderEnabled(false);
                if (product.getStatus() == ProductStatus.OUT_OF_STOCK) {
                    product.setStatus(ProductStatus.ACTIVE);
                }
                product = productRepository.save(product);
            }
        }

        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictProductCaches();
        }
        return enrichSingle(productMapper.toProductResponse(product));
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public Page<ProductResponse> getProducts(int page, int size) {
        String key = "raw:p=" + page + ":s=" + size;
        if (posCacheService != null) {
            CachedPage<ProductResponse> cached = posCacheService.getOrLoad(
                    CacheNames.PRODUCTS_LIST,
                    key,
                    () -> {
                        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
                        return CachedPage.from(
                                enrichPage(productRepository.findAll(pageable).map(productMapper::toProductResponse)));
                    });
            return cached != null ? cached.toPage() : Page.empty();
        }
        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        return enrichPage(productRepository.findAll(pageable).map(productMapper::toProductResponse));
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public Page<ProductResponse> filterProducts(ProductFilterRequest request) {
        int pageIndex = Math.max(0, request.getPage() - 1);
        int pageSize = request.getSize() > 0 ? request.getSize() : 10;

        String keyword = trimToNull(request.getKeyword());
        String productCode = trimToNull(request.getProductCode());
        String categoryName = trimToNull(request.getCategoryName());
        ProductStatus status = parseStatus(request.getStatus());
        BigDecimal price = parsePrice(request.getPrice());

        String cacheKey = buildFilterCacheKey(
                pageIndex, pageSize, keyword, productCode, categoryName, price, status,
                request.getSortByPrice(), request.getSortByName(), request.getSortByCreatedAt());

        if (posCacheService != null) {
            CachedPage<ProductResponse> cached = posCacheService.getOrLoad(
                    CacheNames.PRODUCTS_LIST,
                    cacheKey,
                    () -> CachedPage.from(loadFilteredProductsFromDb(
                            request, pageIndex, pageSize, keyword, productCode, categoryName, price, status)));
            return cached != null ? cached.toPage() : Page.empty();
        }

        return loadFilteredProductsFromDb(request, pageIndex, pageSize, keyword, productCode, categoryName, price,
                status);
    }

    private Page<ProductResponse> loadFilteredProductsFromDb(
            ProductFilterRequest request,
            int pageIndex,
            int pageSize,
            String keyword,
            String productCode,
            String categoryName,
            BigDecimal price,
            ProductStatus status) {
        List<Sort.Order> orders = new ArrayList<>();

        Optional.ofNullable(request.getSortByPrice())
                .map(String::toUpperCase)
                .ifPresent(sort -> orders.add("ASC".equals(sort) ? Sort.Order.asc("price") : Sort.Order.desc("price")));

        Optional.ofNullable(request.getSortByName())
                .map(String::toUpperCase)
                .ifPresent(sort -> orders.add("ASC".equals(sort) ? Sort.Order.asc("name") : Sort.Order.desc("name")));

        Optional.ofNullable(request.getSortByCreatedAt())
                .map(String::toUpperCase)
                .ifPresent(sort -> orders
                        .add("ASC".equals(sort) ? Sort.Order.asc("createdAt") : Sort.Order.desc("createdAt")));

        if (orders.isEmpty()) {
            orders.add(Sort.Order.desc("createdAt"));
        }

        Pageable pageable = PageRequest.of(pageIndex, pageSize, Sort.by(orders));

        Page<Product> productPage = productRepository.filterProducts(
                keyword,
                productCode,
                categoryName,
                price,
                status,
                pageable);

        return enrichPage(productPage.map(productMapper::toProductResponse));
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public ProductResponse getProductCode(String productCode) {
        String code = productCode != null ? productCode.trim() : "";
        String key = "code:" + code.toUpperCase();
        if (posCacheService != null) {
            return posCacheService.getOrLoad(CacheNames.PRODUCTS_DETAIL, key,
                    () -> enrichSingle(productMapper.toProductResponse(
                            productRepository.findByProductCodeIgnoreCase(code)
                                    .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_NOT_FOUND)))));
        }
        return enrichSingle(productMapper.toProductResponse(
                productRepository.findByProductCodeIgnoreCase(code)
                        .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_NOT_FOUND))));
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public void deleteProduct(String productId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_NOT_FOUND));

        if (productRecipeRepository != null && productRecipeRepository.countByIngredient_Id(productId) > 0) {
            throw new AppException(ErrorCode.INVALID_REQUEST,
                    "Không thể xóa nguyên liệu đang được dùng trong công thức pha chế.");
        }

        boolean hasOrderHistory = orderDetailRepository.existsByProductId(productId);
        boolean hasImportHistory = importOrderDetailRepository.existsByProductId(productId);

        if (hasOrderHistory || hasImportHistory) {
            product.setStatus(ProductStatus.DISCONTINUED);
            productRepository.save(product);
        } else {
            if (productRecipeRepository != null) {
                productRecipeRepository.deleteByProduct_Id(productId);
            }
            productRepository.delete(product);
        }

        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictProductCaches();
        }
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    public Map<String, Object> getProductStatistics() {
        if (posCacheService != null) {
            return posCacheService.getOrLoad(CacheNames.PRODUCTS_STATS, "summary", this::loadProductStatsFromDb);
        }
        return loadProductStatsFromDb();
    }

    private Map<String, Object> loadProductStatsFromDb() {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalProducts", productRepository.count());
        stats.put("activeProducts", productRepository.countByStatus(ProductStatus.ACTIVE));
        stats.put("inactiveProducts", productRepository.countByStatus(ProductStatus.OUT_OF_STOCK));
        stats.put("pendingProducts", productRepository.countByStatus(ProductStatus.DISCONTINUED));
        return stats;
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public ProductResponse changerStatus(String productId, ProductStatus status) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_NOT_FOUND));

        if (product.getStatus() == ProductStatus.DISCONTINUED && status != ProductStatus.DISCONTINUED) {
            throw new AppException(ErrorCode.PRODUCT_DISCONTINUED);
        }

        if (product.getProductType() != ProductType.PREPARED
                && status == ProductStatus.ACTIVE
                && product.getStock() <= 0) {
            throw new AppException(ErrorCode.PRODUCT_OUT_OF_STOCK);
        }

        product.setStatus(status);
        ProductResponse response = enrichSingle(productMapper.toProductResponse(productRepository.save(product)));
        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictProductCaches();
        }
        return response;
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE')")
    public List<ProductResponse> getProductsBySupplier(String supplierId) {
        if (posCacheService != null) {
            return posCacheService.getOrLoad(
                    CacheNames.PRODUCTS_BY_SUPPLIER,
                    supplierId,
                    () -> new ArrayList<>(enrichResponses(productRepository.findBySupplier_Id(supplierId).stream()
                            .map(productMapper::toProductResponse)
                            .toList())));
        }
        return new ArrayList<>(enrichResponses(productRepository.findBySupplier_Id(supplierId).stream()
                .map(productMapper::toProductResponse)
                .toList()));
    }

    private ProductStatus parseStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        try {
            return ProductStatus.valueOf(rawStatus.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new AppException(ErrorCode.INVALID_STATUS);
        }
    }

    private BigDecimal parsePrice(String rawPrice) {
        if (rawPrice == null || rawPrice.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(rawPrice.trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    private String trimToNull(String s) {
        if (s == null)
            return null;
        String t = s.trim();
        return t.isBlank() ? null : t;
    }

    /**
     * Xác thực mã sản phẩm 6 chữ số, khớp tiền tố danh mục (99 cho Nguyên liệu,
     * 11/12/... theo danh mục) và không trùng lặp.
     */
    private String validateProductCodeForCategory(String rawCode, Category category, String existingCode) {
        String code = rawCode.trim();
        if (!code.matches("^\\d{6}$")) {
            throw new AppException(ErrorCode.INVALID_REQUEST,
                    "Mã sản phẩm phải gồm đúng 6 chữ số (VD: Nguyên liệu 990001, Danh mục 1: 110001, Danh mục 2: 120001)");
        }
        if (category != null) {
            String expectedPrefix = categoryService.getEffectivePrefix(category);
            if (!code.startsWith(expectedPrefix)) {
                throw new AppException(ErrorCode.INVALID_REQUEST,
                        String.format(
                                "Mã sản phẩm thuộc danh mục '%s' phải bắt đầu bằng '%s' và gồm đúng 6 chữ số (VD: %s0001, %s0002)",
                                category.getName(), expectedPrefix, expectedPrefix, expectedPrefix));
            }
        }
        boolean isChanged = existingCode == null || !code.equalsIgnoreCase(existingCode);
        if (isChanged && productRepository.existsByProductCodeIgnoreCase(code)) {
            throw new AppException(ErrorCode.PRODUCT_CODE_EXISTED);
        }
        return code;
    }

    @Override
    public String generateNextProductCode(String categoryName) {
        if (categoryName == null || categoryName.isBlank()) {
            throw new AppException(ErrorCode.CATEGORY_NOT_FOUND, "Vui lòng chọn danh mục để sinh mã sản phẩm");
        }
        Category category = categoryRepository.findByName(categoryName.trim())
                .orElseThrow(() -> new AppException(ErrorCode.CATEGORY_NOT_FOUND,
                        "Không tìm thấy danh mục: " + categoryName));

        String prefix = categoryService.getEffectivePrefix(category);

        List<String> codes = productRepository.findCodesByPrefix(prefix);
        int maxSeq = 0;
        for (String c : codes) {
            if (c != null && c.length() == 6 && c.startsWith(prefix)) {
                try {
                    int seq = Integer.parseInt(c.substring(2));
                    if (seq > maxSeq) {
                        maxSeq = seq;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }

        int nextSeq = maxSeq + 1;
        String nextCode = String.format("%s%04d", prefix, nextSeq);
        while (productRepository.existsByProductCodeIgnoreCase(nextCode)) {
            nextSeq++;
            nextCode = String.format("%s%04d", prefix, nextSeq);
        }
        return nextCode;
    }

    private String buildFilterCacheKey(
            int pageIndex, int pageSize, String keyword, String productCode,
            String categoryName, BigDecimal price, ProductStatus status,
            String sortByPrice, String sortByName, String sortByCreatedAt) {
        return String.format("p=%d:s=%d:kw=%s:code=%s:cat=%s:price=%s:st=%s:sp=%s:sn=%s:sc=%s",
                pageIndex,
                pageSize,
                keyword != null ? keyword.toLowerCase() : "-",
                productCode != null ? productCode.toLowerCase() : "-",
                categoryName != null ? categoryName.toLowerCase() : "-",
                price != null ? price.stripTrailingZeros().toPlainString() : "-",
                status != null ? status.name() : "-",
                sortByPrice != null ? sortByPrice.trim().toUpperCase() : "-",
                sortByName != null ? sortByName.trim().toUpperCase() : "-",
                sortByCreatedAt != null ? sortByCreatedAt.trim().toUpperCase() : "-");
    }

    private void applyReorderSettings(Product product, ProductRequest request) {
        if (request == null) {
            return;
        }
        applyReorderSettings(
                product,
                request.getAutoReorderEnabled(),
                request.getMinStock(),
                request.getTargetStock(),
                request.getPackSize());
    }

    private void applyReorderSettings(
            Product product,
            Boolean autoReorderEnabled,
            Integer minStock,
            Integer targetStock,
            Integer packSize) {
        if (autoReorderEnabled != null) {
            product.setAutoReorderEnabled(autoReorderEnabled);
        } else if (product.getAutoReorderEnabled() == null) {
            product.setAutoReorderEnabled(true);
        }
        if (minStock != null) {
            if (minStock < 0) {
                throw new IllegalArgumentException("Ngưỡng tồn kho tối thiểu không được âm.");
            }
            product.setMinStock(minStock);
        }
        if (targetStock != null) {
            if (targetStock < 0) {
                throw new IllegalArgumentException("Tồn kho mục tiêu không được âm.");
            }
            product.setTargetStock(targetStock);
        }
        if (packSize != null) {
            if (packSize < 1) {
                throw new IllegalArgumentException("Quy cách đóng gói tối thiểu là 1.");
            }
            product.setPackSize(packSize);
        }

        if (Boolean.TRUE.equals(product.getAutoReorderEnabled())) {
            int effectiveMin = product.getMinStock() != null ? product.getMinStock() : 5;
            product.setMinStock(effectiveMin);
            if (product.getTargetStock() == null || product.getTargetStock() <= 0) {
                product.setTargetStock(Math.max(effectiveMin * 3, effectiveMin + 10));
            }
            if (product.getPackSize() == null || product.getPackSize() < 1) {
                product.setPackSize(1);
            }
        }

        if (product.getMinStock() != null
                && product.getTargetStock() != null
                && product.getTargetStock() < product.getMinStock()) {
            throw new IllegalArgumentException("Mức tồn kho mục tiêu phải lớn hơn hoặc bằng ngưỡng đặt hàng lại.");
        }
    }

    private ProductType resolveProductType(ProductType requestedType, Category category, ProductType existingType) {
        if (requestedType != null) {
            return requestedType;
        }
        if (category != null && categoryService.isIngredientCategory(category.getName())) {
            return ProductType.INGREDIENT;
        }
        if (existingType != null) {
            return existingType;
        }
        return ProductType.READY_TO_SELL;
    }

    private void applyUnitConversion(Product product, ProductRequest request) {
        if (request == null) {
            return;
        }
        if (request.getRecipeUnit() != null && !request.getRecipeUnit().isBlank()) {
            product.setRecipeUnit(request.getRecipeUnit().trim());
        } else if (product.getRecipeUnit() == null || product.getRecipeUnit().isBlank()) {
            product.setRecipeUnit(product.getUnit());
        }
        if (request.getConversionFactor() != null) {
            if (request.getConversionFactor().compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Hệ số quy đổi đơn vị phải lớn hơn 0.");
            }
            product.setConversionFactor(request.getConversionFactor());
        } else if (product.getConversionFactor() == null) {
            product.setConversionFactor(BigDecimal.ONE);
        }
        if (product.getFractionalUsed() == null) {
            product.setFractionalUsed(BigDecimal.ZERO);
        }
    }

    private ProductResponse enrichSingle(ProductResponse response) {
        if (response == null) {
            return null;
        }
        enrichResponses(List.of(response));
        return response;
    }

    private Page<ProductResponse> enrichPage(Page<ProductResponse> page) {
        if (page != null && page.hasContent()) {
            enrichResponses(page.getContent());
        }
        return page;
    }

    private List<ProductResponse> enrichResponses(List<ProductResponse> responses) {
        if (responses == null || responses.isEmpty()) {
            return responses;
        }
        if (productRecipeRepository == null) {
            for (ProductResponse resp : responses) {
                if (resp != null && resp.getRecipes() == null) {
                    resp.setRecipes(List.of());
                }
            }
            return responses;
        }

        List<String> productIds = responses.stream()
                .map(ProductResponse::getId)
                .filter(Objects::nonNull)
                .toList();
        if (productIds.isEmpty()) {
            return responses;
        }

        Map<String, List<ProductRecipe>> recipesByProductId = new HashMap<>();
        List<ProductRecipe> allRecipes = productRecipeRepository.findByProduct_IdIn(productIds);
        if (allRecipes != null) {
            for (ProductRecipe recipe : allRecipes) {
                if (recipe.getProduct() != null && recipe.getProduct().getId() != null) {
                    recipesByProductId
                            .computeIfAbsent(recipe.getProduct().getId(), k -> new ArrayList<>())
                            .add(recipe);
                }
            }
        }

        for (ProductResponse resp : responses) {
            if (resp == null || resp.getId() == null)
                continue;
            List<ProductRecipe> itemEntities = recipesByProductId.getOrDefault(resp.getId(), List.of());
            if (itemEntities.isEmpty()) {
                resp.setRecipes(List.of());
                continue;
            }
            List<ProductRecipeItemResponse> itemDtos = new ArrayList<>();
            int minServings = Integer.MAX_VALUE;
            BigDecimal totalCost = BigDecimal.ZERO;

            for (ProductRecipe r : itemEntities) {
                ProductRecipeItemResponse dto = toRecipeItemResponse(r);
                itemDtos.add(dto);
                if (dto.getEstimatedItemCost() != null) {
                    totalCost = totalCost.add(dto.getEstimatedItemCost());
                }
                if (r.getIngredient() != null && r.getQuantityRequired() != null
                        && r.getQuantityRequired().compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal avail = r.getIngredient().getAvailableRecipeQuantity();
                    int possible = avail.divideToIntegralValue(r.getQuantityRequired()).intValue();
                    minServings = Math.min(minServings, possible);
                }
            }

            resp.setRecipes(itemDtos);
            resp.setRecipeCost(totalCost.setScale(0, RoundingMode.HALF_UP));
            resp.setAvailableServings(minServings == Integer.MAX_VALUE ? 0 : Math.max(0, minServings));
        }

        return responses;
    }

    private ProductRecipeItemResponse toRecipeItemResponse(ProductRecipe r) {
        Product ing = r.getIngredient();
        BigDecimal qty = r.getQuantityRequired() != null ? r.getQuantityRequired() : BigDecimal.ZERO;
        BigDecimal itemCost = BigDecimal.ZERO;
        BigDecimal avail = BigDecimal.ZERO;
        String ingRecipeUnit = r.getUnit();

        if (ing != null) {
            avail = ing.getAvailableRecipeQuantity();
            ingRecipeUnit = ing.getEffectiveRecipeUnit();
            BigDecimal unitCost = ing.getCost() != null ? ing.getCost() : BigDecimal.ZERO;
            BigDecimal factor = ing.getEffectiveConversionFactor();
            itemCost = unitCost
                    .multiply(qty)
                    .divide(factor, 2, RoundingMode.HALF_UP);
        }

        return ProductRecipeItemResponse.builder()
                .id(r.getId())
                .ingredientId(ing != null ? ing.getId() : null)
                .ingredientCode(ing != null ? ing.getProductCode() : null)
                .ingredientName(ing != null ? ing.getName() : null)
                .quantityRequired(qty)
                .unit(r.getUnit() != null ? r.getUnit() : ingRecipeUnit)
                .ingredientRecipeUnit(ingRecipeUnit)
                .ingredientAvailableRecipeQuantity(avail)
                .estimatedItemCost(itemCost)
                .build();
    }
}
