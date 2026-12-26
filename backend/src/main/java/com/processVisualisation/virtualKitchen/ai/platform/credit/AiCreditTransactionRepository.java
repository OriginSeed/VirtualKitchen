package com.processVisualisation.virtualKitchen.ai.platform.credit;

import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface AiCreditTransactionRepository extends MongoRepository<AiCreditTransaction, String> {
    List<AiCreditTransaction> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<AiCreditTransaction> findByUserIdAndAmountNotOrderByCreatedAtDesc(Long userId, int amount, Pageable page);
}
