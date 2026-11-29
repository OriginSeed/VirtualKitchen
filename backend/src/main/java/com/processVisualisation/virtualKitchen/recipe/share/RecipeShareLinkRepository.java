package com.processVisualisation.virtualKitchen.recipe.share;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface RecipeShareLinkRepository extends MongoRepository<RecipeShareLink, String> {

    Optional<RecipeShareLink> findByToken(String token);

    Optional<RecipeShareLink> findFirstByVersionGroupIdAndRevokedAtIsNull(Long versionGroupId);
}
