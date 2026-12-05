package com.possystem.backend.product.service.impl;

import com.possystem.backend.category.entity.Category;
import com.possystem.backend.category.repository.CategoryRepository;
import com.possystem.backend.category.service.CategoryService;
import com.possystem.backend.common.cache.CacheInvalidationService;
import com.possystem.backend.common.cache.PosCacheService;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.common.observability.PosBusinessMetrics;
import com.possystem.backend.common.outbox.service.OutboxPublisher;
import com.possystem.backend.common.service.CloudinaryService;
import com.possystem.backend.common.util.mapper.ProductMapper;
import com.possystem.backend.importorder.repository.ImportOrderDetailRepository;
import com.possystem.backend.order.repository.OrderDetailRepository;
import com.possystem.backend.product.dto.ProductRequest;
import com.possystem.backend.product.dto.ProductResponse;
import com.possystem.backend.product.entity.Product;
import com.possystem.backend.product.repository.ProductRepository;
import com.possystem.backend.product.repository.StockMovementRepository;
import com.possystem.backend.supplier.entity.Supplier;
import com.possystem.backend.supplier.repository.SupplierRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductCodeGenerationTest {

    @Mock CategoryRepository categoryRepository;
    @Mock CategoryService categoryService;
    @Mock SupplierRepository supplierRepository;
    @Mock ProductRepository productRepository;
    @Mock CloudinaryService cloudinaryService;
    @Mock ProductMapper productMapper;
    @Mock OrderDetailRepository orderDetailRepository;
    @Mock ImportOrderDetailRepository importOrderDetailRepository;
    @Mock PosCacheService posCacheService;
    @Mock CacheInvalidationService cacheInvalidationService;
    @Mock StockMovementRepository stockMovementRepository;
    @Mock OutboxPublisher outboxPublisher;
    @Mock PosBusinessMetrics businessMetrics;

    @InjectMocks
    ProductServiceImpl productService;

    Category ingredientCat;
    Category cat1;
    Category cat2;
    Supplier supplier;

    @BeforeEach
    void setUp() {
        ingredientCat = Category.builder()
                .name("INGREDIENT")
                .description("Nguyên liệu thô")
                .prefixCode("99")
                .build();
        ingredientCat.setId("cat-90");

        cat1 = Category.builder()
                .name("Cà Phê")
                .description("Danh mục 1")
                .prefixCode("11")
                .build();
        cat1.setId("cat-11");

        cat2 = Category.builder()
                .name("Trà & Trái Cây")
                .description("Danh mục 2")
                .prefixCode("12")
                .build();
        cat2.setId("cat-12");

        supplier = Supplier.builder()
                .name("NPP Test")
                .build();
        supplier.setId("sup-01");
    }

    @Test
    @DisplayName("1. Nguyên liệu (INGREDIENT): Sinh mã bắt đầu bằng 99, thứ tự đầu tiên là 990001")
    void generateNextProductCode_whenIngredientCategory_firstCode_returns990001() {
        when(categoryRepository.findByName("INGREDIENT")).thenReturn(Optional.of(ingredientCat));
        when(categoryService.getEffectivePrefix(ingredientCat)).thenReturn("99");
        when(productRepository.findCodesByPrefix("99")).thenReturn(Collections.emptyList());
        when(productRepository.existsByProductCodeIgnoreCase("990001")).thenReturn(false);

        String code = productService.generateNextProductCode("INGREDIENT");

        assertEquals("990001", code);
        assertEquals(6, code.length());
        assertTrue(code.startsWith("99"));
    }

    @Test
    @DisplayName("2. Nguyên liệu: Khi đã có 990001 thì sinh mã tiếp theo là 990002")
    void generateNextProductCode_whenIngredientCategoryHasExisting_returns990002() {
        when(categoryRepository.findByName("INGREDIENT")).thenReturn(Optional.of(ingredientCat));
        when(categoryService.getEffectivePrefix(ingredientCat)).thenReturn("99");
        when(productRepository.findCodesByPrefix("99")).thenReturn(List.of("990001"));
        when(productRepository.existsByProductCodeIgnoreCase("990002")).thenReturn(false);

        String code = productService.generateNextProductCode("INGREDIENT");

        assertEquals("990002", code);
        assertEquals(6, code.length());
    }

    @Test
    @DisplayName("3. Danh mục 1 (Cà Phê): Sinh mã bắt đầu bằng 11, thứ tự đầu tiên là 110001")
    void generateNextProductCode_whenCategory1_returns110001() {
        when(categoryRepository.findByName("Cà Phê")).thenReturn(Optional.of(cat1));
        when(categoryService.getEffectivePrefix(cat1)).thenReturn("11");
        when(productRepository.findCodesByPrefix("11")).thenReturn(Collections.emptyList());
        when(productRepository.existsByProductCodeIgnoreCase("110001")).thenReturn(false);

        String code = productService.generateNextProductCode("Cà Phê");

        assertEquals("110001", code);
        assertEquals(6, code.length());
        assertTrue(code.startsWith("11"));
    }

    @Test
    @DisplayName("4. Danh mục 1: Khi đã có 110001 thì sinh mã tiếp theo là 110002")
    void generateNextProductCode_whenCategory1HasExisting_returns110002() {
        when(categoryRepository.findByName("Cà Phê")).thenReturn(Optional.of(cat1));
        when(categoryService.getEffectivePrefix(cat1)).thenReturn("11");
        when(productRepository.findCodesByPrefix("11")).thenReturn(List.of("110001"));
        when(productRepository.existsByProductCodeIgnoreCase("110002")).thenReturn(false);

        String code = productService.generateNextProductCode("Cà Phê");

        assertEquals("110002", code);
        assertEquals(6, code.length());
    }

    @Test
    @DisplayName("5. Danh mục 2 (Trà & Trái Cây): Sinh mã bắt đầu bằng 12, ví dụ 120001 và 120002")
    void generateNextProductCode_whenCategory2_returns120001And120002() {
        when(categoryRepository.findByName("Trà & Trái Cây")).thenReturn(Optional.of(cat2));
        when(categoryService.getEffectivePrefix(cat2)).thenReturn("12");
        when(productRepository.findCodesByPrefix("12")).thenReturn(Collections.emptyList());
        when(productRepository.existsByProductCodeIgnoreCase("120001")).thenReturn(false);

        String code1 = productService.generateNextProductCode("Trà & Trái Cây");
        assertEquals("120001", code1);

        // Giả lập khi đã có 120001
        when(productRepository.findCodesByPrefix("12")).thenReturn(List.of("120001"));
        when(productRepository.existsByProductCodeIgnoreCase("120002")).thenReturn(false);

        String code2 = productService.generateNextProductCode("Trà & Trái Cây");
        assertEquals("120002", code2);
    }

    @Test
    @DisplayName("6. Validation: Mã sản phẩm không đủ 6 chữ số sẽ bị từ chối")
    void createProduct_whenProductCodeNot6Digits_throwsException() {
        ProductRequest req = ProductRequest.builder()
                .productCode("12345") // 5 chữ số
                .name("Sản phẩm lỗi")
                .categoryName("Cà Phê")
                .supplierName("NPP Test")
                .price(BigDecimal.valueOf(30000))
                .cost(BigDecimal.valueOf(10000))
                .stock(BigDecimal.valueOf(10))
                .build();

        when(categoryRepository.findByName("Cà Phê")).thenReturn(Optional.of(cat1));

        AppException ex = assertThrows(AppException.class, () -> productService.create(req, null));
        assertEquals(ErrorCode.INVALID_REQUEST, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("6 chữ số"));
    }

    @Test
    @DisplayName("7. Auto-Generate: Khi tạo sản phẩm mà để trống mã, hệ thống tự động cấp mã 6 số theo danh mục")
    void createProduct_whenProductCodeBlank_autoGeneratesCode() {
        ProductRequest req = ProductRequest.builder()
                .productCode("") // để trống
                .name("Cà Phê Muối")
                .categoryName("Cà Phê")
                .supplierName("NPP Test")
                .price(BigDecimal.valueOf(35000))
                .cost(BigDecimal.valueOf(12000))
                .stock(BigDecimal.valueOf(50))
                .build();

        when(categoryRepository.findByName("Cà Phê")).thenReturn(Optional.of(cat1));
        when(categoryService.getEffectivePrefix(cat1)).thenReturn("11");
        when(productRepository.findCodesByPrefix("11")).thenReturn(Collections.emptyList());
        when(productRepository.existsByProductCodeIgnoreCase("110001")).thenReturn(false);

        when(supplierRepository.findByName("NPP Test")).thenReturn(Optional.of(supplier));
        when(productMapper.toProduct(req)).thenReturn(new Product());
        when(productRepository.save(any(Product.class))).thenAnswer(invocation -> {
            Product p = invocation.getArgument(0);
            return p;
        });
        when(productMapper.toProductResponse(any(Product.class))).thenAnswer(invocation -> {
            Product p = invocation.getArgument(0);
            return ProductResponse.builder().productCode(p.getProductCode()).name(p.getName()).build();
        });

        ProductResponse resp = productService.create(req, null);

        assertNotNull(resp);
        assertEquals("110001", resp.getProductCode());
    }

    @Test
    @DisplayName("8. Validation: Nguyên liệu (INGREDIENT) nhập sai tiền tố khác 99 sẽ bị từ chối")
    void createProduct_whenIngredientHasWrongPrefix_throwsException() {
        ProductRequest req = ProductRequest.builder()
                .productCode("110001")
                .name("Hạt Cà Phê")
                .categoryName("INGREDIENT")
                .supplierName("NPP Test")
                .price(BigDecimal.ZERO)
                .cost(BigDecimal.valueOf(180000))
                .stock(BigDecimal.valueOf(10))
                .build();

        when(categoryRepository.findByName("INGREDIENT")).thenReturn(Optional.of(ingredientCat));
        when(categoryService.getEffectivePrefix(ingredientCat)).thenReturn("99");

        AppException ex = assertThrows(AppException.class, () -> productService.create(req, null));
        assertEquals(ErrorCode.INVALID_REQUEST, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("99"));
    }

    @Test
    @DisplayName("9. Validation: Sản phẩm theo danh mục nhập sai tiền tố của danh mục khác sẽ bị từ chối")
    void createProduct_whenCategoryProductHasWrongPrefix_throwsException() {
        ProductRequest req = ProductRequest.builder()
                .productCode("990001")
                .name("Cà Phê Đen")
                .categoryName("Cà Phê")
                .supplierName("NPP Test")
                .price(BigDecimal.valueOf(25000))
                .cost(BigDecimal.valueOf(7000))
                .stock(BigDecimal.valueOf(50))
                .build();

        when(categoryRepository.findByName("Cà Phê")).thenReturn(Optional.of(cat1));
        when(categoryService.getEffectivePrefix(cat1)).thenReturn("11");

        AppException ex = assertThrows(AppException.class, () -> productService.create(req, null));
        assertEquals(ErrorCode.INVALID_REQUEST, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("11"));
    }
}
