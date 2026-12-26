package com.processVisualisation.virtualKitchen.store.repository;

import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Spring Data MongoDB repository for {@link Ingredient} catalog documents,
 * keyed by the numeric sequence id assigned at creation time.
 */
@Repository
public interface IngredientRepository extends MongoRepository<Ingredient, Long> {

    /** The items with this name, whatever the capitals. */
    List<Ingredient> findByNameIgnoreCase(String name);
}