package com.possystem.backend.product.repository;

import com.possystem.backend.product.entity.ProductRecipe;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface ProductRecipeRepository extends JpaRepository<ProductRecipe, String> {

    @EntityGraph(attributePaths = {"ingredient"})
    List<ProductRecipe> findByProduct_Id(String productId);

    @EntityGraph(attributePaths = {"ingredient", "product"})
    List<ProductRecipe> findByProduct_IdIn(Collection<String> productIds);

    void deleteByProduct_Id(String productId);

    long countByIngredient_Id(String ingredientId);
}
