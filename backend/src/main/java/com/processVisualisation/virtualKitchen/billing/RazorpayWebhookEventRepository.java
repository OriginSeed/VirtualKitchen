package com.processVisualisation.virtualKitchen.billing;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface RazorpayWebhookEventRepository extends MongoRepository<RazorpayWebhookEvent, String> {
}
