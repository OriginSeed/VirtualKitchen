package com.processVisualisation.virtualKitchen.auth.service;

import com.processVisualisation.virtualKitchen.auth.exception.AuthException;
import com.processVisualisation.virtualKitchen.auth.model.DeliveryAddress;
import com.processVisualisation.virtualKitchen.auth.model.User;
import com.processVisualisation.virtualKitchen.auth.model.UserType;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * Changes to an existing account. Each writes only its own fields, so a change made at the same moment on another
 * device (a new name, a new password, a sign-in) is never undone by an older copy of the account.
 */
@Component
public class UserUpdates {

    private final MongoTemplate mongoTemplate;

    public UserUpdates(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    /** @param passwordHash the password chosen by the person who has the mailbox; null keeps the account's own */
    public User verifyEmail(Long userId, String passwordHash) {
        Update update = new Update().set("emailVerified", true);
        if (passwordHash != null) {
            update.set("passwordHash", passwordHash);
        }
        return apply(userId, update);
    }

    /**
     * Marks the address verified for someone who proved it is theirs without the account's password. Whoever set that
     * password may be someone else, so it stops working.
     */
    public User verifyEmailAndDropPassword(Long userId) {
        return apply(userId, new Update().set("emailVerified", true).unset("passwordHash"));
    }

    /** @param dropPassword the address was never verified before, see {@link #verifyEmailAndDropPassword} */
    public User linkGoogle(Long userId, String googleId, boolean dropPassword) {
        Update update = new Update().set("googleId", googleId).set("emailVerified", true);
        if (dropPassword) {
            update.unset("passwordHash");
        }
        return apply(userId, update);
    }

    /** Sets a new password after a reset code: it proves the address too, and every earlier sign-in ends. */
    public User resetPassword(Long userId, String passwordHash, Instant now) {
        return apply(userId, new Update().set("passwordHash", passwordHash).set("emailVerified", true)
                .set("signInsValidFrom", now));
    }

    public User changeType(Long userId, UserType type) {
        return apply(userId, new Update().set("userType", type));
    }

    public User rename(Long userId, String name) {
        return apply(userId, new Update().set("name", name));
    }

    public User changeDeliveryAddress(Long userId, DeliveryAddress address) {
        return apply(userId, new Update().set("deliveryAddress", address));
    }

    private User apply(Long userId, Update update) {
        User updated = mongoTemplate.findAndModify(Query.query(where("_id").is(userId)),
                update.set("updatedAt", LocalDateTime.now()), FindAndModifyOptions.options().returnNew(true), User.class);
        if (updated == null) {
            throw new AuthException("This account no longer exists.", HttpStatus.UNAUTHORIZED);
        }
        return updated;
    }
}
