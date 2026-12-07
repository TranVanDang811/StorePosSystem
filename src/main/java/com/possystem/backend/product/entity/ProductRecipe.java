package com.possystem.backend.product.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.possystem.backend.common.entity.AbstractEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Entity
@Table(
        name = "product_recipe",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_product_recipe_item", columnNames = {"product_id", "ingredient_id"})
        }
)
public class ProductRecipe extends AbstractEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    @JsonIgnore
    Product product;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ingredient_id", nullable = false)
    Product ingredient;

    @Column(name = "quantity_required", nullable = false, precision = 12, scale = 3)
    BigDecimal quantityRequired;

    @Column(length = 30)
    String unit;
}
