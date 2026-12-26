package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/** The names of the recipes everybody can see, so a run doesn't make a dish the app already has. */
@Component
public class PublicRecipeNames {

    private final MongoTemplate mongoTemplate;

    public PublicRecipeNames(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    /** What two spellings of one dish have in common: "Dal Makhani", "dal-makhani" and "Dal  makhani " are the same. */
    public static String key(String name) {
        if (name == null) return "";
        // Only accents go: other marks are vowels in scripts such as Devanagari.
        return Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ")
                .strip();
    }

    public List<String> all() {
        return publicRecipes().stream().map(RecipeTemplate::getName).filter(Objects::nonNull).toList();
    }

    /** Whether another recipe with this name is public. */
    public boolean isTaken(String name, Long exceptRecipeId) {
        String key = key(name);
        return publicRecipes().stream()
                .anyMatch(recipe -> !Objects.equals(recipe.getId(), exceptRecipeId) && key(recipe.getName()).equals(key));
    }

    private List<RecipeTemplate> publicRecipes() {
        Query query = Query.query(where("visibility").is(Visibility.PUBLIC).and("primaryVersion").ne(false));
        query.fields().include("name");
        return mongoTemplate.find(query, RecipeTemplate.class);
    }
}
