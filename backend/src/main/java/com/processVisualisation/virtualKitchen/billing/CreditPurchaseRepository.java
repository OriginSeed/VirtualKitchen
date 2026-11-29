package com.processVisualisation.virtualKitchen.billing;

import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CreditPurchaseRepository extends MongoRepository<CreditPurchase, String> {

    List<CreditPurchase> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable page);

    Optional<CreditPurchase> findByRazorpayOrderId(String razorpayOrderId);

    Optional<CreditPurchase> findByRazorpayPaymentId(String razorpayPaymentId);

    long countByUserIdAndStatusAndCreatedAtAfter(Long userId, CreditPurchaseStatus status, Instant after);

    List<CreditPurchase> findByOrderByCreatedAtDesc(Pageable page);

    List<CreditPurchase> findByStatusOrderByCreatedAtDesc(CreditPurchaseStatus status, Pageable page);

    List<CreditPurchase> findByUserIdOrderByCreatedAtDesc(Long userId);
}
