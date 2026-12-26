package com.processVisualisation.virtualKitchen.admin.users;

import com.processVisualisation.virtualKitchen.ai.platform.credit.AiCreditTransaction;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditService;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditTransactionType;
import com.processVisualisation.virtualKitchen.ai.platform.credit.UserAiCredit;
import com.processVisualisation.virtualKitchen.auth.model.User;
import com.processVisualisation.virtualKitchen.auth.model.UserStatus;
import com.processVisualisation.virtualKitchen.auth.model.UserType;
import com.processVisualisation.virtualKitchen.billing.CreditPurchaseService;
import com.processVisualisation.virtualKitchen.billing.dto.BillingDtos.PurchaseResponse;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.regex.Pattern;

/** Finds users for an admin, and shows one user's credits and purchases. Read-only. */
@Service
public class AdminUserService {

    static final int MAX_PAGE_SIZE = 50;
    private static final int RECENT_CREDIT_CHANGES = 30;
    private static final int RECENT_PURCHASES = 20;

    /** A user as admins see them: never the password hash or the delivery address. */
    public record UserRow(Long id, String name, String email, UserType userType, UserStatus status, boolean emailVerified,
                          LocalDateTime createdAt, LocalDateTime lastLoginAt) {
        static UserRow of(User user) {
            return new UserRow(user.getId(), user.getName(), user.getEmail(), user.getUserType(), user.getStatus(),
                    user.isEmailVerified(), user.getCreatedAt(), user.getLastLoginAt());
        }
    }

    public record UserPage(List<UserRow> items, long total) {
    }

    /** A user's balance; {@code null} in {@link UserDetails} until they first use something that needs credits. */
    public record Credits(int available, int reserved, int purchased) {
        static Credits of(UserAiCredit account) {
            return new Credits(account.getAvailableBalance(), account.getReservedBalance(), account.getLifetimePurchasedCredits());
        }
    }

    public record CreditChange(String id, CreditTransactionType type, int amount, int balanceAfter, LocalDateTime createdAt) {
        static CreditChange of(AiCreditTransaction entry) {
            return new CreditChange(entry.getId(), entry.getType(), entry.getAmount(), entry.getBalanceAfter(), entry.getCreatedAt());
        }
    }

    public record UserDetails(UserRow user, Credits credits, List<CreditChange> creditChanges, List<PurchaseResponse> purchases) {
    }

    private final MongoTemplate mongoTemplate;
    private final CreditService creditService;
    private final CreditPurchaseService purchaseService;

    public AdminUserService(MongoTemplate mongoTemplate, CreditService creditService, CreditPurchaseService purchaseService) {
        this.mongoTemplate = mongoTemplate;
        this.creditService = creditService;
        this.purchaseService = purchaseService;
    }

    /** Users whose name or email contains {@code text}, or whose id it is; everyone when it is blank. Newest first. */
    public UserPage search(String text, int page, int size) {
        int limit = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        Query matching = new Query(matching(text));
        long total = mongoTemplate.count(matching, User.class);
        List<UserRow> items = mongoTemplate.find(
                        matching.with(Sort.by(Sort.Direction.DESC, "_id")).skip((long) Math.max(page, 0) * limit).limit(limit), User.class)
                .stream().map(UserRow::of).toList();
        return new UserPage(items, total);
    }

    private static Criteria matching(String text) {
        String wanted = text == null ? "" : text.strip();
        if (wanted.isEmpty()) {
            return new Criteria();
        }
        // Quoted: what an admin types is text to find, never a pattern.
        String pattern = Pattern.quote(wanted);
        List<Criteria> any = new ArrayList<>(List.of(
                Criteria.where("name").regex(pattern, "i"),
                Criteria.where("email").regex(pattern, "i")));
        if (wanted.matches("\\d{1,18}")) {
            any.add(Criteria.where("_id").is(Long.valueOf(wanted)));
        }
        return new Criteria().orOperator(any);
    }

    /** @throws NoSuchElementException when there is no such user */
    public UserDetails details(Long userId) {
        User user = mongoTemplate.findById(userId, User.class);
        if (user == null) {
            throw new NoSuchElementException("No user " + userId);
        }
        return new UserDetails(
                UserRow.of(user),
                creditService.findAccount(userId).map(Credits::of).orElse(null),
                creditService.recentBalanceChanges(userId, RECENT_CREDIT_CHANGES).stream().map(CreditChange::of).toList(),
                purchaseService.adminList(null, userId, RECENT_PURCHASES).stream().map(PurchaseResponse::of).toList());
    }
}
