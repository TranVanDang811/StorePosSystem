package com.possystem.backend.importorder.service.impl;

import com.possystem.backend.common.cache.CacheInvalidationService;
import com.possystem.backend.common.enums.ImportStatus;
import com.possystem.backend.common.enums.ProductStatus;
import com.possystem.backend.common.util.mapper.ImportOrderMapper;
import com.possystem.backend.importorder.dto.AutoReorderRunResponse;
import com.possystem.backend.importorder.dto.AutoReorderSuggestionResponse;
import com.possystem.backend.importorder.dto.ImportOrderResponse;
import com.possystem.backend.importorder.entity.ImportOrder;
import com.possystem.backend.importorder.entity.ImportOrderDetail;
import com.possystem.backend.importorder.repository.ImportOrderDetailRepository;
import com.possystem.backend.importorder.repository.ImportOrderRepository;
import com.possystem.backend.importorder.util.ImportOrderExcelExporter;
import com.possystem.backend.notification.service.RealtimeNotificationService;
import com.possystem.backend.product.entity.Product;
import com.possystem.backend.product.repository.ProductRepository;
import com.possystem.backend.supplier.entity.Supplier;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AutoReorderServiceImplTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private ImportOrderRepository importOrderRepository;

    @Mock
    private ImportOrderDetailRepository importOrderDetailRepository;

    @Mock
    private ImportOrderMapper importOrderMapper;

    @Mock
    private CacheInvalidationService cacheInvalidationService;

    @Mock
    private RealtimeNotificationService realtimeNotificationService;

    private AutoReorderServiceImpl autoReorderService;

    private Supplier supplier1;
    private Supplier supplier2;

    @BeforeEach
    void setUp() {
        autoReorderService = new AutoReorderServiceImpl(
                productRepository,
                importOrderRepository,
                importOrderDetailRepository,
                importOrderMapper,
                cacheInvalidationService,
                realtimeNotificationService,
                null
        );

        supplier1 = Supplier.builder()
                .name("NCC Sữa Tươi")
                .email("ncc1@example.com")
                .phone("0901112222")
                .build();
        supplier1.setId("sup-1");

        supplier2 = Supplier.builder()
                .name("NCC Trà Hạt")
                .email("ncc2@example.com")
                .phone("0903334444")
                .build();
        supplier2.setId("sup-2");
    }

    @Test
    @DisplayName("Unit Test: Tính bội số quy cách và bỏ qua mặt hàng đã có đơn chờ nhập phủ ngưỡng")
    void previewAutoReorderSuggestions_AppliesPackRoundingAndDeduplication() {
        Product needsReorder = Product.builder()
                .productCode("990001")
                .name("Sữa tươi 1L")
                .unit("Hộp")
                .stock(8)
                .minStock(10)
                .targetStock(50)
                .packSize(12)
                .autoReorderEnabled(true)
                .cost(BigDecimal.valueOf(30000))
                .status(ProductStatus.ACTIVE)
                .supplier(supplier1)
                .build();
        needsReorder.setId("prod-1");

        Product coveredByPending = Product.builder()
                .productCode("990002")
                .name("Đường cát")
                .unit("Kg")
                .stock(4)
                .minStock(10)
                .targetStock(30)
                .packSize(5)
                .autoReorderEnabled(true)
                .cost(BigDecimal.valueOf(20000))
                .status(ProductStatus.ACTIVE)
                .supplier(supplier1)
                .build();
        coveredByPending.setId("prod-2");

        when(productRepository.findAutoReorderEligibleProducts())
                .thenReturn(List.of(needsReorder, coveredByPending));
        when(importOrderDetailRepository.findAllPendingIncomingQuantities())
                .thenReturn(List.<Object[]>of(new Object[]{"prod-2", 20L}));

        List<AutoReorderSuggestionResponse> result = autoReorderService.previewAutoReorderSuggestions();

        assertEquals(1, result.size());
        AutoReorderSuggestionResponse suggestion = result.get(0);
        assertEquals("prod-1", suggestion.getProductId());
        // deficit = 50 - 8 = 42, rounded up to multiple of packSize 12 => 48
        assertEquals(48, suggestion.getSuggestedQuantity());
        assertEquals(0, BigDecimal.valueOf(1440000).compareTo(suggestion.getEstimatedTotalCost()));
    }

    @Test
    @DisplayName("Unit Test: Gom các sản phẩm thiếu theo nhà cung cấp tạo phiếu DRAFT tự động")
    void executeAutoReorderForAll_GroupsBySupplierAndCreatesDraftOrders() {
        Product p1 = Product.builder()
                .productCode("990001")
                .name("Sữa tươi")
                .stock(2)
                .minStock(10)
                .targetStock(25)
                .packSize(1)
                .autoReorderEnabled(true)
                .cost(BigDecimal.valueOf(30000))
                .status(ProductStatus.ACTIVE)
                .supplier(supplier1)
                .build();
        p1.setId("prod-1");

        Product p2 = Product.builder()
                .productCode("990003")
                .name("Sữa đặc")
                .stock(0)
                .minStock(5)
                .targetStock(20)
                .packSize(1)
                .autoReorderEnabled(true)
                .cost(BigDecimal.valueOf(25000))
                .status(ProductStatus.OUT_OF_STOCK)
                .supplier(supplier1)
                .build();
        p2.setId("prod-3");

        Product p3 = Product.builder()
                .productCode("990004")
                .name("Trà Ô Long")
                .stock(3)
                .minStock(5)
                .targetStock(15)
                .packSize(1)
                .autoReorderEnabled(true)
                .cost(BigDecimal.valueOf(120000))
                .status(ProductStatus.ACTIVE)
                .supplier(supplier2)
                .build();
        p3.setId("prod-4");

        when(productRepository.findAutoReorderEligibleProducts()).thenReturn(List.of(p1, p2, p3));
        when(importOrderDetailRepository.findAllPendingIncomingQuantities()).thenReturn(List.of());
        when(importOrderRepository.findBySupplier_IdAndStatusAndAutoGeneratedTrue(anyString(), eq(ImportStatus.DRAFT)))
                .thenReturn(List.of());
        when(importOrderRepository.save(any(ImportOrder.class))).thenAnswer(inv -> {
            ImportOrder o = inv.getArgument(0);
            if (o.getId() == null) {
                o.setId("io-" + o.getSupplier().getId());
            }
            return o;
        });
        when(importOrderMapper.toResponse(any(ImportOrder.class))).thenAnswer(inv -> {
            ImportOrder o = inv.getArgument(0);
            return ImportOrderResponse.builder()
                    .id(o.getId())
                    .status(o.getStatus())
                    .autoGenerated(o.getAutoGenerated())
                    .totalQuantity(o.getTotalQuantity())
                    .totalPrice(o.getTotalPrice())
                    .supplierId(o.getSupplier().getId())
                    .build();
        });

        AutoReorderRunResponse response = autoReorderService.executeAutoReorderForAll(true);

        assertEquals(3, response.getCheckedProductsCount());
        assertEquals(3, response.getTriggeredProductsCount());
        assertEquals(2, response.getCreatedOrdersCount());
        assertEquals(0, response.getUpdatedOrdersCount());

        ArgumentCaptor<ImportOrder> savedCaptor = ArgumentCaptor.forClass(ImportOrder.class);
        verify(importOrderRepository, times(2)).save(savedCaptor.capture());
        List<ImportOrder> savedOrders = savedCaptor.getAllValues();

        ImportOrder sup1Order = savedOrders.stream()
                .filter(o -> "sup-1".equals(o.getSupplier().getId()))
                .findFirst()
                .orElseThrow();
        assertEquals(ImportStatus.DRAFT, sup1Order.getStatus());
        assertTrue(Boolean.TRUE.equals(sup1Order.getAutoGenerated()));
        assertEquals(2, sup1Order.getImportDetails().size());
        // p1 needs 23, p2 needs 20 => 43
        assertEquals(43, sup1Order.getTotalQuantity());

        verify(realtimeNotificationService).broadcastAutoReorderAlert(2, 0, 3);
        verify(cacheInvalidationService).evictReportCaches();
    }

    @Test
    @DisplayName("Unit Test: Gộp sản phẩm mới thiếu vào phiếu DRAFT tự động sẵn có của cùng NCC")
    void executeAutoReorderForAll_MergesIntoExistingAutoDraft() {
        Product existingItem = Product.builder()
                .productCode("990001")
                .name("Sữa tươi")
                .stock(5)
                .minStock(10)
                .targetStock(30)
                .packSize(1)
                .autoReorderEnabled(true)
                .cost(BigDecimal.valueOf(30000))
                .status(ProductStatus.ACTIVE)
                .supplier(supplier1)
                .build();
        existingItem.setId("prod-1");

        Product newLowItem = Product.builder()
                .productCode("990002")
                .name("Trân châu")
                .stock(2)
                .minStock(8)
                .targetStock(20)
                .packSize(1)
                .autoReorderEnabled(true)
                .cost(BigDecimal.valueOf(40000))
                .status(ProductStatus.ACTIVE)
                .supplier(supplier1)
                .build();
        newLowItem.setId("prod-2");

        ImportOrderDetail existingDetail = ImportOrderDetail.builder()
                .product(existingItem)
                .quantity(25)
                .receivedQuantity(0)
                .confirmedQuantity(0)
                .importPrice(BigDecimal.valueOf(30000))
                .build();

        ImportOrder existingDraft = ImportOrder.builder()
                .id("io-existing")
                .supplier(supplier1)
                .status(ImportStatus.DRAFT)
                .autoGenerated(true)
                .importDate(LocalDateTime.now())
                .totalQuantity(25)
                .totalPrice(BigDecimal.valueOf(750000))
                .importDetails(new ArrayList<>(List.of(existingDetail)))
                .build();
        existingDetail.setImportOrder(existingDraft);

        when(productRepository.findAutoReorderEligibleProducts()).thenReturn(List.of(existingItem, newLowItem));
        // prod-1 already has 25 pending on the existing draft => effectiveStock = 30 > 10 => not re-triggered
        when(importOrderDetailRepository.findAllPendingIncomingQuantities())
                .thenReturn(List.<Object[]>of(new Object[]{"prod-1", 25L}));
        when(importOrderRepository.findBySupplier_IdAndStatusAndAutoGeneratedTrue("sup-1", ImportStatus.DRAFT))
                .thenReturn(List.of(existingDraft));
        when(importOrderRepository.save(any(ImportOrder.class))).thenAnswer(inv -> inv.getArgument(0));
        when(importOrderMapper.toResponse(any(ImportOrder.class))).thenReturn(
                ImportOrderResponse.builder().id("io-existing").status(ImportStatus.DRAFT).totalQuantity(43).build()
        );

        AutoReorderRunResponse response = autoReorderService.executeAutoReorderForAll(false);

        assertEquals(1, response.getTriggeredProductsCount());
        assertEquals(0, response.getCreatedOrdersCount());
        assertEquals(1, response.getUpdatedOrdersCount());
        assertEquals(2, existingDraft.getImportDetails().size());
        // 25 (existing) + 18 (new for prod-2: target 20 - stock 2) = 43
        assertEquals(43, existingDraft.getTotalQuantity());
        verifyNoInteractions(realtimeNotificationService);
    }

    @Test
    @DisplayName("Unit Test: Xuất file Excel chi tiết Purchase Order hợp lệ")
    void exportSinglePurchaseOrderToExcel_ProducesValidWorkbook() throws Exception {
        Product p = Product.builder()
                .productCode("990001")
                .name("Cà phê Arabica")
                .unit("Kg")
                .build();
        ImportOrderDetail detail = ImportOrderDetail.builder()
                .product(p)
                .quantity(10)
                .importPrice(BigDecimal.valueOf(180000))
                .build();
        ImportOrder order = ImportOrder.builder()
                .id("order-12345678")
                .supplier(supplier1)
                .importDate(LocalDateTime.now())
                .totalQuantity(10)
                .totalPrice(BigDecimal.valueOf(1800000))
                .note("Đơn tự động")
                .importDetails(List.of(detail))
                .build();

        ByteArrayInputStream stream = ImportOrderExcelExporter.exportSinglePurchaseOrderToExcel(order);
        try (Workbook wb = new XSSFWorkbook(stream)) {
            assertEquals(1, wb.getNumberOfSheets());
            assertEquals("Don Dat Hang", wb.getSheetAt(0).getSheetName());
            assertEquals("Cà phê Arabica", wb.getSheetAt(0).getRow(7).getCell(2).getStringCellValue());
        }
    }

    @Test
    @DisplayName("Unit Test: Không ghi đè số lượng quản lý đã sửa trong DRAFT hoặc đơn đã đặt trong ngày")
    void executeAutoReorderForAll_ProtectsManagerEditedDraftAndOrderedTodayItems() {
        Product draftEditedItem = Product.builder()
                .productCode("990001")
                .name("Sữa tươi")
                .stock(2)
                .minStock(10)
                .targetStock(30)
                .packSize(1)
                .autoReorderEnabled(true)
                .cost(BigDecimal.valueOf(30000))
                .status(ProductStatus.ACTIVE)
                .supplier(supplier1)
                .build();
        draftEditedItem.setId("prod-draft");

        Product orderedTodayItem = Product.builder()
                .productCode("990002")
                .name("Bánh croissant")
                .stock(1)
                .minStock(5)
                .targetStock(20)
                .packSize(1)
                .autoReorderEnabled(null) // default-on
                .cost(BigDecimal.valueOf(15000))
                .status(ProductStatus.ACTIVE)
                .supplier(supplier1)
                .build();
        orderedTodayItem.setId("prod-today");

        when(productRepository.findAutoReorderEligibleProducts())
                .thenReturn(List.of(draftEditedItem, orderedTodayItem));
        // Even though pending (2) keeps effectiveStock <= minStock, both are protected
        when(importOrderDetailRepository.findAllPendingIncomingQuantities())
                .thenReturn(List.<Object[]>of(
                        new Object[]{"prod-draft", 2L},
                        new Object[]{"prod-today", 2L}
                ));
        when(importOrderDetailRepository.findProductIdsInOpenDrafts())
                .thenReturn(List.of("prod-draft"));
        when(importOrderDetailRepository.findProductIdsOrderedSince(any(LocalDateTime.class)))
                .thenReturn(List.of("prod-today"));

        AutoReorderRunResponse response = autoReorderService.executeAutoReorderForAll(false);

        assertEquals(0, response.getTriggeredProductsCount());
        assertEquals(0, response.getCreatedOrdersCount());
        assertEquals(0, response.getUpdatedOrdersCount());
        verify(importOrderRepository, never()).save(any(ImportOrder.class));
    }

    @Test
    @DisplayName("Unit Test: Sản phẩm chưa cấu hình riêng (autoReorderEnabled=null, minStock=null) vẫn tự đặt theo ngưỡng mặc định 5")
    void previewAutoReorderSuggestions_IncludesNullConfigLowStockProductAndSkipsExplicitlyDisabled() {
        Product defaultLow = Product.builder()
                .productCode("110001")
                .name("Trà đào")
                .stock(3)
                .minStock(null)
                .targetStock(null)
                .autoReorderEnabled(null)
                .cost(BigDecimal.valueOf(20000))
                .status(ProductStatus.ACTIVE)
                .supplier(supplier1)
                .build();
        defaultLow.setId("prod-default");

        Product explicitlyOff = Product.builder()
                .productCode("110002")
                .name("Món tạm tắt")
                .stock(1)
                .autoReorderEnabled(false)
                .status(ProductStatus.ACTIVE)
                .supplier(supplier1)
                .build();
        explicitlyOff.setId("prod-off");

        when(productRepository.findAutoReorderEligibleProducts())
                .thenReturn(List.of(defaultLow, explicitlyOff));
        when(importOrderDetailRepository.findAllPendingIncomingQuantities()).thenReturn(List.of());

        List<AutoReorderSuggestionResponse> list = autoReorderService.previewAutoReorderSuggestions();

        assertEquals(1, list.size());
        assertEquals("prod-default", list.get(0).getProductId());
        assertEquals(5, list.get(0).getMinStock());
        assertEquals(15, list.get(0).getTargetStock());
        assertEquals(12, list.get(0).getSuggestedQuantity());
    }
}
