package com.possystem.backend.config;

import com.possystem.backend.category.entity.Category;
import com.possystem.backend.category.repository.CategoryRepository;
import com.possystem.backend.common.cache.CacheInvalidationService;
import com.possystem.backend.common.enums.ProductStatus;
import com.possystem.backend.common.enums.ProductType;
import com.possystem.backend.product.entity.Product;
import com.possystem.backend.product.entity.ProductRecipe;
import com.possystem.backend.product.repository.ProductRecipeRepository;
import com.possystem.backend.product.repository.ProductRepository;
import com.possystem.backend.supplier.entity.Supplier;
import com.possystem.backend.supplier.repository.SupplierRepository;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Configuration
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class CatalogDataInitializer {

    private record CategorySeed(String name, String prefixCode, String description) {}
    private record SupplierSeed(String name, String phone, String email, String address) {}
    private record ProductSeed(
            String productCode,
            String name,
            String price,
            String cost,
            String unit,
            int stock,
            String imageUrl,
            String categoryName,
            String supplierName) {}

    private static final List<CategorySeed> CATEGORY_SEEDS = List.of(
            new CategorySeed("Cà Phê", "11", "Cà phê pha phin truyền thống và máy espresso chuẩn gu người Việt"),
            new CategorySeed("Trà & Trái Cây", "12", "Trà thảo mộc, trà hoa quả tươi mát thanh nhiệt mát lạnh"),
            new CategorySeed("Trà Sữa", "13", "Trà sữa đậm vị kem béo thơm ngon cùng đa dạng topping trân châu thạch"),
            new CategorySeed("Đá Xay & Sinh Tố", "14", "Thức uống đá xay mát lạnh tuyết bông, sinh tố trái cây bổ dưỡng"),
            new CategorySeed("Bánh & Đồ Ăn Nhẹ", "15", "Bánh ngọt châu Âu, bánh mì que giòn rụm và đồ ăn vặt nhâm nhi"),
            new CategorySeed("INGREDIENT", "99", "Nguyên liệu pha chế thô, hạt cà phê, sữa, siro và vật tư tiêu hao")
    );

    private static final List<SupplierSeed> SUPPLIER_SEEDS = List.of(
            new SupplierSeed("NPP Cà Phê Cao Nguyên Buôn Ma Thuột", "0901234567", "contact@caphecaonguyen.vn", "Buôn Ma Thuột, Đắk Lắk"),
            new SupplierSeed("Công Ty Cổ Phần Sữa Dalat Milk", "02633848888", "sales@dalatmilk.vn", "Đơn Dương, Lâm Đồng"),
            new SupplierSeed("Công Ty TNHH Siro & Topping Monin Việt Nam", "02839998888", "order@monin.vn", "Quận 1, TP. Hồ Chí Minh"),
            new SupplierSeed("Tân Nhất Hương Bakery & Nguyên Liệu Làm Bánh", "02862903738", "info@tannhathuong.com", "Tân Bình, TP. Hồ Chí Minh"),
            new SupplierSeed("Công Ty Bao Bì & Vật Tư Quán POS Xanh", "0918765432", "posxanh@baobi.vn", "Cầu Giấy, Hà Nội")
    );

    private static final List<ProductSeed> PRODUCT_SEEDS = List.of(
            // 1. Cà Phê (11xxxx - 11 món)
            new ProductSeed("110001", "Cà Phê Đen Đá Phin", "25000", "6500", "ly", 150,
                    "https://images.unsplash.com/photo-1514432324607-a09d9b4aefdd?auto=format&fit=crop&w=600&q=80",
                    "Cà Phê", "NPP Cà Phê Cao Nguyên Buôn Ma Thuột"),
            new ProductSeed("110002", "Cà Phê Sữa Đá Đẳng Cấp", "29000", "8000", "ly", 200,
                    "https://images.unsplash.com/photo-1517701550927-30cf4ba1dba5?auto=format&fit=crop&w=600&q=80",
                    "Cà Phê", "NPP Cà Phê Cao Nguyên Buôn Ma Thuột"),
            new ProductSeed("110003", "Bạc Xỉu 3 Tầng Sữa Đá", "32000", "9000", "ly", 120,
                    "https://images.unsplash.com/photo-1572442388796-11668a67e53d?auto=format&fit=crop&w=600&q=80",
                    "Cà Phê", "NPP Cà Phê Cao Nguyên Buôn Ma Thuột"),
            new ProductSeed("110004", "Cà Phê Muối Cố Đô", "35000", "9500", "ly", 180,
                    "https://images.unsplash.com/photo-1541167760496-1628856ab772?auto=format&fit=crop&w=600&q=80",
                    "Cà Phê", "NPP Cà Phê Cao Nguyên Buôn Ma Thuột"),
            new ProductSeed("110005", "Cà Phê Trứng Hà Nội", "39000", "11000", "ly", 60,
                    "https://images.unsplash.com/photo-1509785307050-d4066910ec1e?auto=format&fit=crop&w=600&q=80",
                    "Cà Phê", "NPP Cà Phê Cao Nguyên Buôn Ma Thuột"),
            new ProductSeed("110006", "Espresso Ý Single Shot", "30000", "7000", "ly", 100,
                    "https://images.unsplash.com/photo-1510591509098-f4fdc6d0ff04?auto=format&fit=crop&w=600&q=80",
                    "Cà Phê", "NPP Cà Phê Cao Nguyên Buôn Ma Thuột"),
            new ProductSeed("110007", "Americano Đá Thanh Mát", "35000", "7500", "ly", 110,
                    "https://images.unsplash.com/photo-1551030173-122aabc4489c?auto=format&fit=crop&w=600&q=80",
                    "Cà Phê", "NPP Cà Phê Cao Nguyên Buôn Ma Thuột"),
            new ProductSeed("110008", "Caffe Latte Nghệ Thuật", "45000", "12000", "ly", 90,
                    "https://images.unsplash.com/photo-1534778101976-62847782c213?auto=format&fit=crop&w=600&q=80",
                    "Cà Phê", "Công Ty Cổ Phần Sữa Dalat Milk"),
            new ProductSeed("110009", "Cappuccino Rắc Bột Quế", "45000", "12000", "ly", 85,
                    "https://images.unsplash.com/photo-1577968897966-3d4325b36b61?auto=format&fit=crop&w=600&q=80",
                    "Cà Phê", "Công Ty Cổ Phần Sữa Dalat Milk"),
            new ProductSeed("110010", "Cold Brew Cam Vàng Sả Tươi", "48000", "13500", "ly", 70,
                    "https://images.unsplash.com/photo-1517701604599-bb29b565090c?auto=format&fit=crop&w=600&q=80",
                    "Cà Phê", "NPP Cà Phê Cao Nguyên Buôn Ma Thuột"),
            new ProductSeed("110011", "Caramel Macchiato Đá Tầng", "49000", "13500", "ly", 75,
                    "https://images.unsplash.com/photo-1485808191679-5f86510681a2?auto=format&fit=crop&w=600&q=80",
                    "Cà Phê", "Công Ty Cổ Phần Sữa Dalat Milk"),

            // 2. Trà & Trái Cây (12xxxx - 8 món)
            new ProductSeed("120001", "Trà Đào Cam Sả Thượng Hạng", "38000", "9000", "ly", 160,
                    "https://images.unsplash.com/photo-1556679343-c7306c1976bc?auto=format&fit=crop&w=600&q=80",
                    "Trà & Trái Cây", "Công Ty TNHH Siro & Topping Monin Việt Nam"),
            new ProductSeed("120002", "Trà Vải Hoa Hồng Quý Tộc", "42000", "10500", "ly", 130,
                    "https://images.unsplash.com/photo-1597481499750-3e6b22637e12?auto=format&fit=crop&w=600&q=80",
                    "Trà & Trái Cây", "Công Ty TNHH Siro & Topping Monin Việt Nam"),
            new ProductSeed("120003", "Trà Sen Vàng Macchiato", "45000", "11500", "ly", 140,
                    "https://images.unsplash.com/photo-1544787219-7f47ccb76574?auto=format&fit=crop&w=600&q=80",
                    "Trà & Trái Cây", "Công Ty Cổ Phần Sữa Dalat Milk"),
            new ProductSeed("120004", "Trà Oolong Dâu Tây Tươi", "45000", "11000", "ly", 95,
                    "https://images.unsplash.com/photo-1621263764928-df1444c5e859?auto=format&fit=crop&w=600&q=80",
                    "Trà & Trái Cây", "Công Ty TNHH Siro & Topping Monin Việt Nam"),
            new ProductSeed("120005", "Trà Ổi Hồng Chanh Leo", "39000", "9200", "ly", 110,
                    "https://images.unsplash.com/photo-1513558161293-cdaf765ed2fd?auto=format&fit=crop&w=600&q=80",
                    "Trà & Trái Cây", "Công Ty TNHH Siro & Topping Monin Việt Nam"),
            new ProductSeed("120006", "Trà Mãng Cầu Xiêm Tươi", "44000", "11000", "ly", 90,
                    "https://images.unsplash.com/photo-1546173159-315724a31696?auto=format&fit=crop&w=600&q=80",
                    "Trà & Trái Cây", "Công Ty TNHH Siro & Topping Monin Việt Nam"),
            new ProductSeed("120007", "Trà Nhãn Hạt Sen Thanh Nhiệt", "42000", "10000", "ly", 105,
                    "https://images.unsplash.com/photo-1563805042-7684c019e1cb?auto=format&fit=crop&w=600&q=80",
                    "Trà & Trái Cây", "Công Ty TNHH Siro & Topping Monin Việt Nam"),
            new ProductSeed("120008", "Trà Chanh Mật Ong Bạc Hà", "32000", "7500", "ly", 150,
                    "https://images.unsplash.com/photo-1513558161293-cdaf765ed2fd?auto=format&fit=crop&w=600&q=80",
                    "Trà & Trái Cây", "Công Ty TNHH Siro & Topping Monin Việt Nam"),

            // 3. Trà Sữa (13xxxx - 7 món)
            new ProductSeed("130001", "Sữa Tươi Trân Châu Đường Đen", "42000", "10000", "ly", 220,
                    "https://images.unsplash.com/photo-1558857563-b37cf5a9161a?auto=format&fit=crop&w=600&q=80",
                    "Trà Sữa", "Công Ty Cổ Phần Sữa Dalat Milk"),
            new ProductSeed("130002", "Trà Sữa Oolong Nướng Kem Cheese", "45000", "11500", "ly", 175,
                    "https://images.unsplash.com/photo-1576092768241-dec231879fc3?auto=format&fit=crop&w=600&q=80",
                    "Trà Sữa", "Công Ty TNHH Siro & Topping Monin Việt Nam"),
            new ProductSeed("130003", "Trà Sữa Lài Thạch Dừa Giòn", "39000", "9000", "ly", 130,
                    "https://images.unsplash.com/photo-1541658016709-82535e94bc69?auto=format&fit=crop&w=600&q=80",
                    "Trà Sữa", "Công Ty Cổ Phần Sữa Dalat Milk"),
            new ProductSeed("130004", "Trà Sữa Matcha Uji Nhật Bản", "48000", "12800", "ly", 90,
                    "https://images.unsplash.com/photo-1536256263959-770b48d82b0a?auto=format&fit=crop&w=600&q=80",
                    "Trà Sữa", "Công Ty TNHH Siro & Topping Monin Việt Nam"),
            new ProductSeed("130005", "Trà Sữa Khoai Môn Kem Trứng", "44000", "11500", "ly", 115,
                    "https://images.unsplash.com/photo-1563805042-7684c019e1cb?auto=format&fit=crop&w=600&q=80",
                    "Trà Sữa", "Công Ty Cổ Phần Sữa Dalat Milk"),
            new ProductSeed("130006", "Trà Sữa Socola Bỉ Full Topping", "46000", "12000", "ly", 95,
                    "https://images.unsplash.com/photo-1572490122747-3968b75cc699?auto=format&fit=crop&w=600&q=80",
                    "Trà Sữa", "Tân Nhất Hương Bakery & Nguyên Liệu Làm Bánh"),
            new ProductSeed("130007", "Hồng Trà Sữa Bá Tước Trân Châu Trắng", "42000", "10500", "ly", 125,
                    "https://images.unsplash.com/photo-1558857563-b37cf5a9161a?auto=format&fit=crop&w=600&q=80",
                    "Trà Sữa", "Công Ty TNHH Siro & Topping Monin Việt Nam"),

            // 4. Đá Xay & Sinh Tố (14xxxx - 6 món)
            new ProductSeed("140001", "Cà Phê Cốt Dừa Đá Xay", "49000", "13000", "ly", 85,
                    "https://images.unsplash.com/photo-1572490122747-3968b75cc699?auto=format&fit=crop&w=600&q=80",
                    "Đá Xay & Sinh Tố", "NPP Cà Phê Cao Nguyên Buôn Ma Thuột"),
            new ProductSeed("140002", "Matcha Freeze Bánh Oreo Kem Tươi", "52000", "14000", "ly", 70,
                    "https://images.unsplash.com/photo-1589733955941-5eeaf752f6dd?auto=format&fit=crop&w=600&q=80",
                    "Đá Xay & Sinh Tố", "Tân Nhất Hương Bakery & Nguyên Liệu Làm Bánh"),
            new ProductSeed("140003", "Sinh Tố Bơ Sáp Dừa Non", "55000", "15000", "ly", 65,
                    "https://images.unsplash.com/photo-1553530666-ba11a7da3888?auto=format&fit=crop&w=600&q=80",
                    "Đá Xay & Sinh Tố", "Công Ty Cổ Phần Sữa Dalat Milk"),
            new ProductSeed("140004", "Cookie & Cream Đá Xay Socola", "52000", "14000", "ly", 75,
                    "https://images.unsplash.com/photo-1572490122747-3968b75cc699?auto=format&fit=crop&w=600&q=80",
                    "Đá Xay & Sinh Tố", "Tân Nhất Hương Bakery & Nguyên Liệu Làm Bánh"),
            new ProductSeed("140005", "Sinh Tố Xoài Cát Chanh Leo", "48000", "12500", "ly", 80,
                    "https://images.unsplash.com/photo-1546173159-315724a31696?auto=format&fit=crop&w=600&q=80",
                    "Đá Xay & Sinh Tố", "Công Ty TNHH Siro & Topping Monin Việt Nam"),
            new ProductSeed("140006", "Việt Quất Sữa Chua Đá Xay", "50000", "13500", "ly", 70,
                    "https://images.unsplash.com/photo-1553530666-ba11a7da3888?auto=format&fit=crop&w=600&q=80",
                    "Đá Xay & Sinh Tố", "Công Ty Cổ Phần Sữa Dalat Milk"),

            // 5. Bánh & Đồ Ăn Nhẹ (15xxxx - 6 món)
            new ProductSeed("150001", "Bánh Sừng Bò Bơ Pháp (Croissant)", "32000", "11000", "cái", 40,
                    "https://images.unsplash.com/photo-1555507036-ab1f4038808a?auto=format&fit=crop&w=600&q=80",
                    "Bánh & Đồ Ăn Nhẹ", "Tân Nhất Hương Bakery & Nguyên Liệu Làm Bánh"),
            new ProductSeed("150002", "Tiramisu Cà Phê Ý", "42000", "14000", "cái", 35,
                    "https://images.unsplash.com/photo-1571877227200-a0d98ea607e9?auto=format&fit=crop&w=600&q=80",
                    "Bánh & Đồ Ăn Nhẹ", "Tân Nhất Hương Bakery & Nguyên Liệu Làm Bánh"),
            new ProductSeed("150003", "Bánh Mousse Chanh Leo Hoàng Gia", "39000", "12000", "cái", 30,
                    "https://images.unsplash.com/photo-1587314168485-3236d6710814?auto=format&fit=crop&w=600&q=80",
                    "Bánh & Đồ Ăn Nhẹ", "Tân Nhất Hương Bakery & Nguyên Liệu Làm Bánh"),
            new ProductSeed("150004", "Bánh Mì Que Hải Phòng Pate Phô Mai", "20000", "6500", "cái", 50,
                    "https://images.unsplash.com/photo-1509722747041-616f39b57569?auto=format&fit=crop&w=600&q=80",
                    "Bánh & Đồ Ăn Nhẹ", "Tân Nhất Hương Bakery & Nguyên Liệu Làm Bánh"),
            new ProductSeed("150005", "Khô Gà Lá Chanh Xé Cay", "28000", "10000", "đĩa", 80,
                    "https://images.unsplash.com/photo-1568901346375-23c9450c58cd?auto=format&fit=crop&w=600&q=80",
                    "Bánh & Đồ Ăn Nhẹ", "Tân Nhất Hương Bakery & Nguyên Liệu Làm Bánh"),
            new ProductSeed("150006", "Hạt Hướng Dương Ngũ Vị", "15000", "5000", "đĩa", 120,
                    "https://images.unsplash.com/photo-1543168256-418811576931?auto=format&fit=crop&w=600&q=80",
                    "Bánh & Đồ Ăn Nhẹ", "Tân Nhất Hương Bakery & Nguyên Liệu Làm Bánh"),

            // 6. Nguyên Liệu Pha Chế & Tiêu Hao (99xxxx - 12 món)
            new ProductSeed("990001", "Cà Phê Hạt Robusta Buôn Ma Thuột (kg)", "0", "180000", "kg", 100,
                    "https://images.unsplash.com/photo-1587734195503-904fca47e0e9?auto=format&fit=crop&w=600&q=80",
                    "INGREDIENT", "NPP Cà Phê Cao Nguyên Buôn Ma Thuột"),
            new ProductSeed("990002", "Cà Phê Hạt Arabica Cầu Đất (kg)", "0", "280000", "kg", 80,
                    "https://images.unsplash.com/photo-1559056199-641a0ac8b55e?auto=format&fit=crop&w=600&q=80",
                    "INGREDIENT", "NPP Cà Phê Cao Nguyên Buôn Ma Thuột"),
            new ProductSeed("990003", "Sữa Tươi Thanh Trùng Dalat Milk 1L", "0", "38000", "hộp", 240,
                    "https://images.unsplash.com/photo-1550583724-b2692b85b150?auto=format&fit=crop&w=600&q=80",
                    "INGREDIENT", "Công Ty Cổ Phần Sữa Dalat Milk"),
            new ProductSeed("990004", "Sữa Đặc Ngôi Sao Phương Nam Xanh", "0", "22000", "lon", 300,
                    "https://images.unsplash.com/photo-1528750997573-59b89d56f4f7?auto=format&fit=crop&w=600&q=80",
                    "INGREDIENT", "Công Ty Cổ Phần Sữa Dalat Milk"),
            new ProductSeed("990005", "Trà Oolong Thượng Hạng Bảo Lộc (kg)", "0", "250000", "kg", 50,
                    "https://images.unsplash.com/photo-1576092768241-dec231879fc3?auto=format&fit=crop&w=600&q=80",
                    "INGREDIENT", "Công Ty TNHH Siro & Topping Monin Việt Nam"),
            new ProductSeed("990006", "Bột Matcha Uji Kyoto 500g", "0", "650000", "gói", 25,
                    "https://images.unsplash.com/photo-1536256263959-770b48d82b0a?auto=format&fit=crop&w=600&q=80",
                    "INGREDIENT", "Công Ty TNHH Siro & Topping Monin Việt Nam"),
            new ProductSeed("990007", "Siro Đào Monin Chai Thủy Tinh 700ml", "0", "215000", "chai", 60,
                    "https://images.unsplash.com/photo-1551024709-8f23befc6f87?auto=format&fit=crop&w=600&q=80",
                    "INGREDIENT", "Công Ty TNHH Siro & Topping Monin Việt Nam"),
            new ProductSeed("990008", "Đào Ngâm Đường Kronos Hộp 820g", "0", "48000", "hộp", 150,
                    "https://images.unsplash.com/photo-1615485290382-441e4d049cb5?auto=format&fit=crop&w=600&q=80",
                    "INGREDIENT", "Công Ty TNHH Siro & Topping Monin Việt Nam"),
            new ProductSeed("990009", "Kem Béo Thực Vật Richs Lùn 454g", "0", "32000", "hộp", 180,
                    "https://images.unsplash.com/photo-1550583724-b2692b85b150?auto=format&fit=crop&w=600&q=80",
                    "INGREDIENT", "Tân Nhất Hương Bakery & Nguyên Liệu Làm Bánh"),
            new ProductSeed("990010", "Hạt Trân Châu Đen Đài Loan Gói 3kg", "0", "110000", "bịch", 70,
                    "https://images.unsplash.com/photo-1558857563-b37cf5a9161a?auto=format&fit=crop&w=600&q=80",
                    "INGREDIENT", "Công Ty TNHH Siro & Topping Monin Việt Nam"),
            new ProductSeed("990011", "Ly Giấy 2 Lớp Chịu Nhiệt 500ml", "0", "65000", "cây", 200,
                    "https://images.unsplash.com/photo-1514432324607-a09d9b4aefdd?auto=format&fit=crop&w=600&q=80",
                    "INGREDIENT", "Công Ty Bao Bì & Vật Tư Quán POS Xanh"),
            new ProductSeed("990012", "Ống Hút Bã Mía Tự Hủy Sinh Học", "0", "35000", "bịch", 250,
                    "https://images.unsplash.com/photo-1597481499750-3e6b22637e12?auto=format&fit=crop&w=600&q=80",
                    "INGREDIENT", "Công Ty Bao Bì & Vật Tư Quán POS Xanh")
    );

    @Bean
    @Order(2)
    @ConditionalOnProperty(prefix = "app.catalog", name = "init-enabled", havingValue = "true", matchIfMissing = true)
    ApplicationRunner catalogInitRunner(
            CategoryRepository categoryRepository,
            SupplierRepository supplierRepository,
            ProductRepository productRepository,
            ObjectProvider<ProductRecipeRepository> productRecipeRepositoryProvider,
            PlatformTransactionManager transactionManager,
            ObjectProvider<CacheInvalidationService> cacheInvalidationServiceProvider) {

        return args -> {
            TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
            txTemplate.executeWithoutResult(status -> {
                boolean seededProducts = false;
                if (productRepository.count() == 0) {
                    seededProducts = true;
                    log.info("☕ Đang khởi tạo danh mục (11..15, 99), nhà cung cấp & {} sản phẩm Đẳng Cấp Coffee...", PRODUCT_SEEDS.size());

                    Map<String, Category> categoryMap = new HashMap<>();
                    for (CategorySeed cs : CATEGORY_SEEDS) {
                        Category cat = categoryRepository.findByName(cs.name()).orElseGet(() ->
                                categoryRepository.save(Category.builder()
                                        .name(cs.name())
                                        .prefixCode(cs.prefixCode())
                                        .description(cs.description())
                                        .build()));
                        if (cat.getPrefixCode() == null || !cat.getPrefixCode().equals(cs.prefixCode())) {
                            cat.setPrefixCode(cs.prefixCode());
                            cat = categoryRepository.save(cat);
                        }
                        categoryMap.put(cs.name(), cat);
                    }

                    Map<String, Supplier> supplierMap = new HashMap<>();
                    for (SupplierSeed ss : SUPPLIER_SEEDS) {
                        Supplier sup = supplierRepository.findByName(ss.name()).orElseGet(() ->
                                supplierRepository.save(Supplier.builder()
                                        .name(ss.name())
                                        .phone(ss.phone())
                                        .email(ss.email())
                                        .address(ss.address())
                                        .build()));
                        supplierMap.put(ss.name(), sup);
                    }

                    int createdCount = 0;
                    for (ProductSeed ps : PRODUCT_SEEDS) {
                        if (productRepository.existsByProductCodeIgnoreCase(ps.productCode())) {
                            continue;
                        }
                        Product product = Product.builder()
                                .productCode(ps.productCode())
                                .name(ps.name())
                                .price(new BigDecimal(ps.price()))
                                .cost(new BigDecimal(ps.cost()))
                                .unit(ps.unit())
                                .stock(ps.stock())
                                .imageUrl(ps.imageUrl())
                                .status(ps.stock() > 0 ? ProductStatus.ACTIVE : ProductStatus.OUT_OF_STOCK)
                                .category(categoryMap.get(ps.categoryName()))
                                .supplier(supplierMap.get(ps.supplierName()))
                                .build();
                        productRepository.save(product);
                        createdCount++;
                    }
                    log.info("✅ Hoàn tất khởi tạo danh mục & sản phẩm: {} sản phẩm mới được tạo.", createdCount);
                } else {
                    log.info("Catalog already populated ({} products); skipping default catalog seed.", productRepository.count());
                }

                ProductRecipeRepository recipeRepo = productRecipeRepositoryProvider.getIfAvailable();
                if (recipeRepo != null && recipeRepo.count() == 0) {
                    initializeDefaultTypesAndRecipes(productRepository, recipeRepo);
                    seededProducts = true;
                }

                if (seededProducts) {
                    CacheInvalidationService cacheService = cacheInvalidationServiceProvider.getIfAvailable();
                    if (cacheService != null) {
                        cacheService.evictProductCaches();
                        cacheService.evictCategoryCaches();
                        log.info("🧹 Đã làm mới Redis Cache cho danh mục & sản phẩm.");
                    }
                }
            });
        };
    }

    private void initializeDefaultTypesAndRecipes(
            ProductRepository productRepository,
            ProductRecipeRepository recipeRepo) {
        Map<String, Product> byCode = new HashMap<>();
        for (Product p : productRepository.findAll()) {
            if (p.getProductCode() != null) {
                byCode.put(p.getProductCode().trim(), p);
            }
        }
        if (byCode.isEmpty()) {
            return;
        }

        record IngUnit(String recipeUnit, String factor) {}
        Map<String, IngUnit> ingConversions = Map.ofEntries(
                Map.entry("990001", new IngUnit("g", "1000")),
                Map.entry("990002", new IngUnit("g", "1000")),
                Map.entry("990003", new IngUnit("ml", "1000")),
                Map.entry("990004", new IngUnit("ml", "380")),
                Map.entry("990005", new IngUnit("g", "1000")),
                Map.entry("990006", new IngUnit("g", "500")),
                Map.entry("990007", new IngUnit("ml", "700")),
                Map.entry("990008", new IngUnit("g", "820")),
                Map.entry("990009", new IngUnit("ml", "454")),
                Map.entry("990010", new IngUnit("g", "3000")),
                Map.entry("990011", new IngUnit("cái", "50")),
                Map.entry("990012", new IngUnit("cái", "100"))
        );

        for (Product p : byCode.values()) {
            String code = p.getProductCode() != null ? p.getProductCode() : "";
            String catName = p.getCategory() != null ? p.getCategory().getName() : "";
            if ("INGREDIENT".equalsIgnoreCase(catName) || code.startsWith("99")) {
                p.setProductType(ProductType.INGREDIENT);
                IngUnit conv = ingConversions.get(code);
                if (conv != null) {
                    p.setRecipeUnit(conv.recipeUnit());
                    p.setConversionFactor(new BigDecimal(conv.factor()));
                }
                if (p.getFractionalUsed() == null) {
                    p.setFractionalUsed(BigDecimal.ZERO);
                }
                productRepository.save(p);
            } else if (code.startsWith("15")) {
                p.setProductType(ProductType.READY_TO_SELL);
                productRepository.save(p);
            } else if (code.startsWith("11") || code.startsWith("12") || code.startsWith("13") || code.startsWith("14")) {
                p.setProductType(ProductType.PREPARED);
                p.setAutoReorderEnabled(false);
                productRepository.save(p);
            }
        }

        Map<String, List<Object[]>> recipeMap = new java.util.LinkedHashMap<>();
        recipeMap.put("110001", List.of(new Object[]{"990001", 20}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        recipeMap.put("110002", List.of(new Object[]{"990001", 20}, new Object[]{"990004", 35}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        recipeMap.put("110003", List.of(new Object[]{"990001", 15}, new Object[]{"990004", 40}, new Object[]{"990003", 90}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        recipeMap.put("110004", List.of(new Object[]{"990001", 20}, new Object[]{"990004", 30}, new Object[]{"990009", 35}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        recipeMap.put("110005", List.of(new Object[]{"990001", 20}, new Object[]{"990004", 35}, new Object[]{"990009", 30}, new Object[]{"990011", 1}));
        recipeMap.put("110006", List.of(new Object[]{"990002", 18}, new Object[]{"990011", 1}));
        recipeMap.put("110007", List.of(new Object[]{"990002", 18}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        recipeMap.put("110008", List.of(new Object[]{"990002", 18}, new Object[]{"990003", 180}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        recipeMap.put("110009", List.of(new Object[]{"990002", 18}, new Object[]{"990003", 160}, new Object[]{"990011", 1}));
        recipeMap.put("110010", List.of(new Object[]{"990002", 22}, new Object[]{"990007", 20}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        recipeMap.put("110011", List.of(new Object[]{"990002", 18}, new Object[]{"990003", 150}, new Object[]{"990009", 20}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));

        recipeMap.put("120001", List.of(new Object[]{"990005", 8}, new Object[]{"990007", 30}, new Object[]{"990008", 80}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        for (String teaCode : List.of("120002", "120003", "120004", "120005", "120006", "120007", "120008")) {
            recipeMap.put(teaCode, List.of(new Object[]{"990005", 8}, new Object[]{"990007", 25}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        }

        recipeMap.put("130001", List.of(new Object[]{"990003", 180}, new Object[]{"990010", 50}, new Object[]{"990009", 20}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        recipeMap.put("130004", List.of(new Object[]{"990006", 8}, new Object[]{"990003", 120}, new Object[]{"990009", 30}, new Object[]{"990010", 40}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        for (String mtCode : List.of("130002", "130003", "130005", "130006", "130007")) {
            recipeMap.put(mtCode, List.of(new Object[]{"990005", 8}, new Object[]{"990003", 100}, new Object[]{"990009", 30}, new Object[]{"990010", 40}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        }

        recipeMap.put("140001", List.of(new Object[]{"990001", 20}, new Object[]{"990004", 35}, new Object[]{"990009", 60}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        recipeMap.put("140002", List.of(new Object[]{"990006", 10}, new Object[]{"990003", 100}, new Object[]{"990009", 40}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        for (String frCode : List.of("140003", "140004", "140005", "140006")) {
            recipeMap.put(frCode, List.of(new Object[]{"990003", 80}, new Object[]{"990004", 35}, new Object[]{"990009", 30}, new Object[]{"990011", 1}, new Object[]{"990012", 1}));
        }

        int createdRecipes = 0;
        for (Map.Entry<String, List<Object[]>> entry : recipeMap.entrySet()) {
            Product prod = byCode.get(entry.getKey());
            if (prod == null) continue;
            for (Object[] spec : entry.getValue()) {
                Product ing = byCode.get((String) spec[0]);
                if (ing == null) continue;
                recipeRepo.save(ProductRecipe.builder()
                        .product(prod)
                        .ingredient(ing)
                        .quantityRequired(BigDecimal.valueOf(((Number) spec[1]).intValue()))
                        .unit(ing.getEffectiveRecipeUnit())
                        .build());
                createdRecipes++;
            }
        }
        log.info("🧪 Đã khởi tạo {} định mức công thức pha chế (BOM) mẫu cho đồ uống.", createdRecipes);
    }
}
