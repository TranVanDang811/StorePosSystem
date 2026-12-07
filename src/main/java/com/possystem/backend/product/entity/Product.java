package com.possystem.backend.product.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.possystem.backend.category.entity.Category;
import com.possystem.backend.common.enums.ProductStatus;
import com.possystem.backend.common.enums.ProductType;
import com.possystem.backend.common.entity.AbstractEntity;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.supplier.entity.Supplier;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Getter
@Setter
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Entity
@org.hibernate.annotations.BatchSize(size = 50)
@Table(uniqueConstraints = @UniqueConstraint(columnNames = "product_code"))
public class Product extends AbstractEntity {
    @Column(name = "product_code", nullable = false)
    String productCode; // Mã sản phẩm
    String name; // Tên: Đường, Sữa, Trà sữa, Bánh kem
    BigDecimal price; // Giá bán (0 nếu là nguyên liệu)
    BigDecimal cost; // Giá nhập trung bình
    String unit; // kg, g, ml, l, cái, ly...
    int stock; // tồn kho
    String imageUrl;

    Integer minStock; // Ngưỡng tồn kho kích hoạt tự động đặt nhập
    Integer targetStock; // Mức tồn kho mục tiêu sau khi nhập bù
    Integer packSize; // Quy cách đóng gói / bội số đặt hàng (VD: thùng 12 lon)
    @Builder.Default
    Boolean autoReorderEnabled = true;

    @Enumerated(EnumType.STRING)
    @Column(name = "product_type", length = 30)
    @Builder.Default
    ProductType productType = ProductType.READY_TO_SELL;

    @Column(name = "recipe_unit", length = 30)
    String recipeUnit;

    @Column(name = "conversion_factor", precision = 12, scale = 3)
    @Builder.Default
    BigDecimal conversionFactor = BigDecimal.ONE;

    @Column(name = "fractional_used", precision = 12, scale = 3)
    @Builder.Default
    BigDecimal fractionalUsed = BigDecimal.ZERO;

    @Version
    @Builder.Default
    Long version = 0L;

    @Enumerated(EnumType.STRING)
    ProductStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JsonIgnore
    @JoinColumn(name = "supplier_id", nullable = false)
    Supplier supplier;

    @ManyToOne(fetch = FetchType.LAZY)
    @JsonIgnore
    @JoinColumn(name = "category_id", nullable = false)
    Category category; // INGREDIENT, DRINK, CAKE, OTHER

    /**
     * Trừ tồn kho và tự động đổi trạng thái sang OUT_OF_STOCK khi hết hàng.
     */
    public void deductStock(int quantity) {
        if (this.stock < quantity) {
            throw new AppException(ErrorCode.PRODUCT_OUT_OF_STOCK);
        }
        this.stock -= quantity;
        if (this.stock == 0 && this.status != ProductStatus.DISCONTINUED) {
            this.status = ProductStatus.OUT_OF_STOCK;
        }
    }

    /**
     * Cộng thêm tồn kho và kích hoạt lại sản phẩm nếu đang OUT_OF_STOCK.
     */
    public void addStock(int quantity) {
        if (quantity < 0) {
            throw new IllegalArgumentException("Số lượng nhập thêm không được âm");
        }
        this.stock += quantity;
        if (this.stock > 0 && this.status == ProductStatus.OUT_OF_STOCK) {
            this.status = ProductStatus.ACTIVE;
        }
    }

    /**
     * Cập nhật giá vốn bình quân gia quyền (Weighted Moving Average Cost) khi nhập
     * hàng mới.
     * Công thức: ((Tồn cũ * Giá vốn cũ) + (Nhập mới * Giá nhập mới)) / Tổng tồn mới
     */
    public void updateMovingAverageCost(int newQty, BigDecimal newPrice) {
        if (newQty <= 0)
            return;
        int oldStock = Math.max(0, this.stock);
        int totalNewStock = oldStock + newQty;
        BigDecimal currentCost = this.cost != null ? this.cost : BigDecimal.ZERO;
        BigDecimal importPrice = newPrice != null ? newPrice : BigDecimal.ZERO;

        if (totalNewStock > 0) {
            BigDecimal oldTotalValue = currentCost.multiply(BigDecimal.valueOf(oldStock));
            BigDecimal newImportValue = importPrice.multiply(BigDecimal.valueOf(newQty));
            this.cost = oldTotalValue.add(newImportValue)
                    .divide(BigDecimal.valueOf(totalNewStock), 2, RoundingMode.HALF_UP);
        } else {
            this.cost = importPrice;
        }
        this.addStock(newQty);
    }

    /**
     * Ngưỡng đặt hàng lại hiệu lực khi sản phẩm bật tự động nhập hàng.
     */
    @Transient
    public int getEffectiveMinStock() {
        return minStock != null && minStock >= 0 ? minStock : 5;
    }

    /**
     * Mức tồn kho mục tiêu hiệu lực sau khi nhập bù.
     */
    @Transient
    public int getEffectiveTargetStock() {
        int floor = getEffectiveMinStock();
        if (targetStock != null && targetStock > 0) {
            return Math.max(targetStock, floor);
        }
        return Math.max(floor * 3, floor + 10);
    }

    /**
     * Quy cách đóng gói / bội số đặt hàng (tối thiểu 1).
     */
    @Transient
    public int getEffectivePackSize() {
        return packSize != null && packSize > 0 ? packSize : 1;
    }

    @Transient
    public BigDecimal getEffectiveConversionFactor() {
        return conversionFactor != null && conversionFactor.compareTo(BigDecimal.ZERO) > 0
                ? conversionFactor
                : BigDecimal.ONE;
    }

    @Transient
    public String getEffectiveRecipeUnit() {
        return (recipeUnit != null && !recipeUnit.isBlank()) ? recipeUnit.trim() : unit;
    }

    @Transient
    public BigDecimal getAvailableRecipeQuantity() {
        BigDecimal factor = getEffectiveConversionFactor();
        BigDecimal used = fractionalUsed != null ? fractionalUsed : BigDecimal.ZERO;
        return BigDecimal.valueOf(Math.max(0, this.stock))
                .multiply(factor)
                .subtract(used)
                .max(BigDecimal.ZERO);
    }

    /**
     * Trừ nguyên liệu theo đơn vị pha chế (g, ml, cái...) với bộ đệm phần lẻ
     * fractionalUsed.
     * Trả về số đơn vị kho nguyên vẹn vừa được trừ (để ghi StockMovement /
     * AutoReorder).
     */
    public int deductIngredientRecipeQuantity(BigDecimal qtyToDeduct) {
        if (qtyToDeduct == null || qtyToDeduct.compareTo(BigDecimal.ZERO) <= 0) {
            return 0;
        }
        if (getAvailableRecipeQuantity().compareTo(qtyToDeduct) < 0) {
            throw new AppException(ErrorCode.PRODUCT_OUT_OF_STOCK);
        }
        BigDecimal factor = getEffectiveConversionFactor();
        BigDecimal currentUsed = fractionalUsed != null ? fractionalUsed : BigDecimal.ZERO;
        BigDecimal totalUsed = currentUsed.add(qtyToDeduct);
        int wholeUnitsToDeduct = totalUsed.divideToIntegralValue(factor).intValue();
        BigDecimal remainingFraction = totalUsed.remainder(factor);
        if (wholeUnitsToDeduct > 0) {
            this.deductStock(wholeUnitsToDeduct);
        }
        this.fractionalUsed = remainingFraction.setScale(3, RoundingMode.HALF_UP);
        return wholeUnitsToDeduct;
    }

    /**
     * Hoàn trả nguyên liệu theo đơn vị pha chế khi hoàn đơn.
     * Trả về số đơn vị kho nguyên vẹn vừa được hoàn lại.
     */
    public int restoreIngredientRecipeQuantity(BigDecimal qtyToRestore) {
        if (qtyToRestore == null || qtyToRestore.compareTo(BigDecimal.ZERO) <= 0) {
            return 0;
        }
        BigDecimal factor = getEffectiveConversionFactor();
        BigDecimal currentUsed = fractionalUsed != null ? fractionalUsed : BigDecimal.ZERO;
        BigDecimal updatedUsed = currentUsed.subtract(qtyToRestore);
        int wholeUnitsRestored = 0;
        while (updatedUsed.compareTo(BigDecimal.ZERO) < 0) {
            updatedUsed = updatedUsed.add(factor);
            wholeUnitsRestored++;
        }
        if (wholeUnitsRestored > 0) {
            this.addStock(wholeUnitsRestored);
        }
        this.fractionalUsed = updatedUsed.setScale(3, RoundingMode.HALF_UP);
        return wholeUnitsRestored;
    }

    /**
     * Kiểm tra sản phẩm có đủ điều kiện tự động tạo đề xuất nhập hàng hay không.
     * Món chế biến (PREPARED) tự động đặt hàng theo nguyên liệu, không đặt thành
     * phẩm.
     */
    @Transient
    public boolean isAutoReorderActive() {
        return productType != ProductType.PREPARED
                && !Boolean.FALSE.equals(autoReorderEnabled)
                && status != ProductStatus.DISCONTINUED
                && supplier != null;
    }
}
