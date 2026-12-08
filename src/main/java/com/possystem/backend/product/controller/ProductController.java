package com.possystem.backend.product.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.possystem.backend.common.enums.ProductStatus;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.common.response.ApiResponse;
import com.possystem.backend.product.dto.AutoReorderSettingsRequest;
import com.possystem.backend.product.dto.ProductFilterRequest;
import com.possystem.backend.product.dto.ProductRecipeItemResponse;
import com.possystem.backend.product.dto.ProductRecipeUpdateRequest;
import com.possystem.backend.product.dto.ProductRequest;
import com.possystem.backend.product.dto.ProductResponse;
import com.possystem.backend.product.service.ProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import java.util.Set;

@Slf4j
@RestController
@RequestMapping("/products")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Tag(name = "Product Management", description = "Product Management API")
public class ProductController {
    ProductService productService;
    ObjectMapper objectMapper;
    Validator validator;

    private ProductRequest parseAndValidateProduct(String productJson) {
        ProductRequest productRequest;
        try {
            productRequest = objectMapper.readValue(productJson, ProductRequest.class);
        } catch (Exception e) {
            throw new AppException(ErrorCode.INVALID_JSON);
        }
        Set<ConstraintViolation<ProductRequest>> violations = validator.validate(productRequest);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        return productRequest;
    }

    @PostMapping(consumes = {MediaType.MULTIPART_FORM_DATA_VALUE})
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create product", description = "Add new products (with images). Transfer `product` as JSON and `images` as files.")
    public ApiResponse<ProductResponse> create(
            @RequestPart("product") String productJson,
            @RequestPart(value = "images", required = false) MultipartFile images) {
        ProductRequest productRequest = parseAndValidateProduct(productJson);
        return ApiResponse.<ProductResponse>builder()
                .result(productService.create(productRequest, images))
                .build();
    }

    @PutMapping(value = "/{productId}", consumes = {MediaType.MULTIPART_FORM_DATA_VALUE})
    @Operation(summary = "Update product", description = "Update product details (with optional new image). Transfer `product` as JSON and `images` as files.")
    public ApiResponse<ProductResponse> update(
            @PathVariable String productId,
            @RequestPart("product") String productJson,
            @RequestPart(value = "images", required = false) MultipartFile images) {
        ProductRequest productRequest = parseAndValidateProduct(productJson);
        return ApiResponse.<ProductResponse>builder()
                .result(productService.update(productId, productRequest, images))
                .build();
    }

    @PatchMapping("/{productId}/auto-reorder")
    @Operation(summary = "Update auto-reorder thresholds", description = "Allow ADMIN or MANAGE to update auto-reorder settings (enabled, minStock, targetStock, packSize).")
    public ApiResponse<ProductResponse> updateAutoReorderSettings(
            @PathVariable String productId,
            @RequestBody @Valid AutoReorderSettingsRequest request) {
        return ApiResponse.<ProductResponse>builder()
                .result(productService.updateAutoReorderSettings(productId, request))
                .build();
    }

    @GetMapping("/{productId}/recipes")
    @Operation(summary = "Get product BOM recipes", description = "Retrieve ingredient recipe list for a prepared product.")
    public ApiResponse<List<ProductRecipeItemResponse>> getProductRecipes(@PathVariable String productId) {
        return ApiResponse.<List<ProductRecipeItemResponse>>builder()
                .result(productService.getProductRecipes(productId))
                .build();
    }

    @PutMapping("/{productId}/recipes")
    @Operation(summary = "Update product BOM recipes", description = "Allow ADMIN to configure ingredients and quantities for a prepared product.")
    public ApiResponse<ProductResponse> updateProductRecipes(
            @PathVariable String productId,
            @RequestBody @Valid ProductRecipeUpdateRequest request) {
        return ApiResponse.<ProductResponse>builder()
                .result(productService.updateProductRecipes(productId, request))
                .build();
    }

    // Get a list of products with pagination or filter
    @GetMapping
    @Operation(summary = "Get all products", description = "Get a paginated and filtered list of products")
    public ApiResponse<Page<ProductResponse>> getProducts(ProductFilterRequest request) {
        return ApiResponse.<Page<ProductResponse>>builder()
                .result(productService.filterProducts(request))
                .build();
    }

    // Filter products
    @GetMapping("/filter")
    @Operation(summary = "Filter products", description = "Filter products by multiple conditions (name, category, status, price...)")
    public ApiResponse<Page<ProductResponse>> filterProducts(ProductFilterRequest request) {
        return ApiResponse.<Page<ProductResponse>>builder()
                .result(productService.filterProducts(request))
                .build();
    }

    // Auto-generate next 6-digit product code
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    @GetMapping("/generate-code")
    @Operation(summary = "Generate next product code", description = "Tự động sinh mã sản phẩm 6 số theo tiền tố danh mục (Nguyên liệu: 99xxxx, Danh mục: 10xxxx, 11xxxx...)")
    public ApiResponse<Map<String, String>> generateProductCode(@RequestParam String categoryName) {
        String code = productService.generateNextProductCode(categoryName);
        return ApiResponse.<Map<String, String>>builder()
                .result(Map.of(
                        "productCode", code,
                        "categoryName", categoryName
                ))
                .build();
    }

    // Get product by code
    @GetMapping("/{productCode}")
    @Operation(summary = "Get product by code", description = "Get product details by product code (productCode)")
    ApiResponse<ProductResponse> getProductCode(@PathVariable String productCode) {
        return ApiResponse.<ProductResponse>builder()
                .result(productService.getProductCode(productCode))
                .build();
    }

    // Delete product
    @DeleteMapping("/{productId}")
    @Operation(summary = "Delete product", description = "Delete product by ID")
    ApiResponse<Void> deleteProduct(@PathVariable String productId) {
        productService.deleteProduct(productId);
        return ApiResponse.<Void>builder().message("Delete successfully").build();
    }

    // Statistics
    @GetMapping("/statistics")
    @Operation(summary = "Product statistics", description = "Product statistics")
    public ApiResponse<Map<String, Object>> getStats() {
        return ApiResponse.<Map<String, Object>>builder()
                .result(productService.getProductStatistics())
                .build();
    }

    // Change product status
    @PatchMapping("/{productId}")
    @Operation(summary = "Change product status", description = "Update product status (ACTIVE, OUT_OF_STOCK, etc.)")
    public ApiResponse<ProductResponse> changerStatus(
            @PathVariable String productId,
            @RequestParam ProductStatus status) {
        ProductResponse response = productService.changerStatus(productId, status);

        return ApiResponse.<ProductResponse>builder()
                .result(response)
                .build();
    }

    @GetMapping("/by-supplier/{supplierId}")
    public ApiResponse<List<ProductResponse>> getBySupplier(@PathVariable String supplierId) {
        return ApiResponse.success(productService.getProductsBySupplier(supplierId));
    }
}
