package com.processVisualisation.virtualKitchen.ai.assistant.model;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface AssistantThreadRepository extends MongoRepository<AssistantThread, String> {

    Optional<AssistantThread> findByUserIdAndScopeAndRecipeIdAndConversationId(Long userId, AssistantScope scope, Long recipeId,
                                                                               String conversationId);

    long deleteByUserIdAndScopeAndRecipeIdAndConversationId(Long userId, AssistantScope scope, Long recipeId, String conversationId);
}
