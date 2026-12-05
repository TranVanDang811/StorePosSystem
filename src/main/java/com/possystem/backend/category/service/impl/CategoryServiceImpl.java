package com.possystem.backend.category.service.impl;

import com.possystem.backend.category.dto.CategoryRequest;
import com.possystem.backend.category.dto.CategoryResponse;
import com.possystem.backend.category.dto.CategorySummaryResponse;
import com.possystem.backend.category.entity.Category;
import com.possystem.backend.category.repository.CategoryRepository;
import com.possystem.backend.category.service.CategoryService;
import com.possystem.backend.common.cache.CacheInvalidationService;
import com.possystem.backend.common.cache.CacheNames;
import com.possystem.backend.common.cache.CachedPage;
import com.possystem.backend.common.cache.PosCacheService;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.common.util.mapper.CategoryMapper;
import com.possystem.backend.product.repository.ProductRepository;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class CategoryServiceImpl implements CategoryService {
    CategoryRepository categoryRepository;
    CategoryMapper categoryMapper;
    ProductRepository productRepository;
    PosCacheService posCacheService;
    CacheInvalidationService cacheInvalidationService;

    @Override
    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    public CategoryResponse create(CategoryRequest request) {
        if (request.getName() != null) {
            String trimmedName = request.getName().trim();
            if (categoryRepository.findByName(trimmedName).isPresent()) {
                throw new AppException(ErrorCode.CATEGORY_NAME_ALREADY_EXISTS);
            }
        }
        Category category = categoryMapper.toCategory(request);
        if (category.getName() != null) {
            category.setName(category.getName().trim());
        }
        if (request.getPrefixCode() != null && !request.getPrefixCode().isBlank()) {
            category.setPrefixCode(validateAndResolveManualPrefix(request.getPrefixCode(), category.getName(), null));
        } else {
            category.setPrefixCode(calculateNextCategoryPrefix(category.getName()));
        }
        category = categoryRepository.save(category);
        CategoryResponse response = categoryMapper.toCategoryResponse(category);
        response.setPrefixCode(getEffectivePrefix(category));
        response.setProductCount(0L);
        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictCategoryCaches();
        }
        return response;
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    public CategoryResponse update(String id, CategoryRequest request) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.CATEGORY_NOT_FOUND));

        if (request.getName() != null) {
            String newName = request.getName().trim();
            if (!newName.equalsIgnoreCase(category.getName())) {
                Optional<Category> existing = categoryRepository.findByName(newName);
                if (existing.isPresent() && !existing.get().getId().equals(category.getId())) {
                    throw new AppException(ErrorCode.CATEGORY_NAME_ALREADY_EXISTS);
                }
            }
            category.setName(newName);
        }

        if (request.getDescription() != null) {
            category.setDescription(request.getDescription().trim());
        }

        if (request.getPrefixCode() != null && !request.getPrefixCode().isBlank()) {
            category.setPrefixCode(validateAndResolveManualPrefix(request.getPrefixCode(), category.getName(), category.getId()));
        } else if (category.getPrefixCode() == null || category.getPrefixCode().isBlank()) {
            category.setPrefixCode(calculateNextCategoryPrefix(category.getName()));
        }

        Category saved = categoryRepository.save(category);
        CategoryResponse response = categoryMapper.toCategoryResponse(saved);
        response.setPrefixCode(getEffectivePrefix(saved));
        response.setProductCount(productRepository.countByCategory_Id(saved.getId()));
        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictCategoryCaches();
        }
        return response;
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public CategoryResponse getById(String categoryId) {
        if (posCacheService != null) {
            return posCacheService.getOrLoad(CacheNames.CATEGORIES_DETAIL, categoryId, () -> loadCategoryById(categoryId));
        }
        return loadCategoryById(categoryId);
    }

    private CategoryResponse loadCategoryById(String categoryId) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new AppException(ErrorCode.CATEGORY_NOT_FOUND));
        CategoryResponse response = categoryMapper.toCategoryResponse(category);
        response.setPrefixCode(getEffectivePrefix(category));
        response.setProductCount(productRepository.countByCategory_Id(category.getId()));
        return response;
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public Page<CategoryResponse> getAll(int page, int size, String keyword) {
        int safePage = Math.max(0, page);
        int safeSize = size > 0 ? size : 10;
        String kw = (keyword != null && !keyword.trim().isEmpty()) ? keyword.trim() : null;
        String key = String.format("p=%d:s=%d:kw=%s", safePage, safeSize, kw != null ? kw.toLowerCase() : "-");

        if (posCacheService != null) {
            CachedPage<CategoryResponse> cached = posCacheService.getOrLoad(
                    CacheNames.CATEGORIES_LIST,
                    key,
                    () -> CachedPage.from(loadCategoriesFromDb(safePage, safeSize, kw)));
            return cached != null ? cached.toPage() : Page.empty();
        }
        return loadCategoriesFromDb(safePage, safeSize, kw);
    }

    private Page<CategoryResponse> loadCategoriesFromDb(int page, int size, String kw) {
        Pageable pageable = PageRequest.of(page, size);
        Page<Category> categoryPage = categoryRepository.filterCategories(kw, pageable);

        java.util.Map<String, Long> productCountMap = productRepository.countProductsGroupedByCategory()
                .stream()
                .collect(java.util.stream.Collectors.toMap(
                        row -> String.valueOf(row[0]),
                        row -> ((Number) row[1]).longValue(),
                        (v1, v2) -> v1
                ));

        return categoryPage.map(cat -> {
            CategoryResponse res = categoryMapper.toCategoryResponse(cat);
            res.setPrefixCode(getEffectivePrefix(cat));
            res.setProductCount(productCountMap.getOrDefault(cat.getId(), 0L));
            return res;
        });
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public CategorySummaryResponse getSummary() {
        if (posCacheService != null) {
            return posCacheService.getOrLoad(CacheNames.CATEGORIES_SUMMARY, "summary", this::loadSummaryFromDb);
        }
        return loadSummaryFromDb();
    }

    private CategorySummaryResponse loadSummaryFromDb() {
        long totalCategories = categoryRepository.count();
        long categoriesWithProducts = 0;
        long totalProducts = productRepository.count();

        var groupedCounts = productRepository.countProductsGroupedByCategory();
        if (groupedCounts != null) {
            categoriesWithProducts = groupedCounts.size();
        }
        long emptyCategories = Math.max(0, totalCategories - categoriesWithProducts);

        return CategorySummaryResponse.builder()
                .totalCategories(totalCategories)
                .categoriesWithProducts(categoriesWithProducts)
                .emptyCategories(emptyCategories)
                .totalProducts(totalProducts)
                .build();
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    public void delete(String categoryId) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new AppException(ErrorCode.CATEGORY_NOT_FOUND));

        long productCount = productRepository.countByCategory_Id(category.getId());
        if (productCount > 0) {
            throw new AppException(ErrorCode.CATEGORY_HAS_PRODUCTS);
        }

        categoryRepository.delete(category);
        if (cacheInvalidationService != null) {
            cacheInvalidationService.evictCategoryCaches();
        }
    }

    @Override
    public boolean isIngredientCategory(String name) {
        if (name == null) return false;
        String lower = name.trim().toLowerCase();
        return lower.equals("ingredient")
                || lower.contains("nguyên liệu")
                || lower.contains("vật tư")
                || lower.contains("nguyen lieu");
    }

    @Override
    public String getEffectivePrefix(Category category) {
        if (category == null) return "11";
        if (category.getPrefixCode() != null && !category.getPrefixCode().isBlank()) {
            return category.getPrefixCode().trim();
        }
        if (isIngredientCategory(category.getName())) {
            return "99";
        }
        // If cat-11, cat-12, cat-99 in id
        if (category.getId() != null && category.getId().startsWith("cat-")) {
            String suffix = category.getId().replace("cat-", "");
            if (suffix.matches("^\\d{2}$")) {
                return suffix;
            }
        }
        // Fallback: order all non-ingredient categories starting from 11
        java.util.List<Category> all = categoryRepository.findAll(org.springframework.data.domain.Sort.by("createdAt").ascending());
        int index = 0;
        for (Category c : all) {
            if (isIngredientCategory(c.getName())) continue;
            if (c.getId() != null && c.getId().equals(category.getId())) {
                return String.format("%02d", 11 + index);
            }
            index++;
        }
        return "11";
    }

    private String validateAndResolveManualPrefix(String rawPrefix, String categoryName, String currentCategoryId) {
        String prefix = rawPrefix.trim();
        if (!prefix.matches("^\\d{2}$")) {
            throw new AppException(ErrorCode.INVALID_REQUEST,
                    "Mã tiền tố danh mục phải gồm đúng 2 chữ số (VD: 11, 12... hoặc 99 cho Nguyên liệu)");
        }
        if (isIngredientCategory(categoryName)) {
            if (!"99".equals(prefix)) {
                throw new AppException(ErrorCode.INVALID_REQUEST,
                        "Danh mục Nguyên liệu phải sử dụng mã tiền tố 99");
            }
            return "99";
        }
        if ("99".equals(prefix)) {
            throw new AppException(ErrorCode.INVALID_REQUEST,
                    "Mã tiền tố 99 chỉ dành riêng cho danh mục Nguyên liệu");
        }
        for (Category c : categoryRepository.findAll()) {
            if (currentCategoryId != null && currentCategoryId.equals(c.getId())) {
                continue;
            }
            if (prefix.equals(c.getPrefixCode())) {
                throw new AppException(ErrorCode.INVALID_REQUEST,
                        "Mã tiền tố '" + prefix + "' đã được sử dụng cho danh mục '" + c.getName() + "'");
            }
        }
        return prefix;
    }

    private String calculateNextCategoryPrefix(String categoryName) {
        if (isIngredientCategory(categoryName)) {
            return "99";
        }
        java.util.List<Category> all = categoryRepository.findAll();
        java.util.Set<String> used = new java.util.HashSet<>();
        for (Category c : all) {
            if (c.getPrefixCode() != null && c.getPrefixCode().matches("^\\d{2}$")) {
                used.add(c.getPrefixCode());
            }
        }
        for (int i = 11; i <= 98; i++) {
            String code = String.format("%02d", i);
            if (!used.contains(code)) {
                return code;
            }
        }
        return "98";
    }
}
