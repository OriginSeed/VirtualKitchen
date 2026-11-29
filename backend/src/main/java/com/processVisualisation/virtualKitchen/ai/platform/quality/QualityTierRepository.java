package com.processVisualisation.virtualKitchen.ai.platform.quality;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface QualityTierRepository extends MongoRepository<QualityTier, String> {
}
