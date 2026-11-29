package com.processVisualisation.virtualKitchen.ai.assistant.profile;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface UserHealthProfileRepository extends MongoRepository<UserHealthProfile, Long> {
}
