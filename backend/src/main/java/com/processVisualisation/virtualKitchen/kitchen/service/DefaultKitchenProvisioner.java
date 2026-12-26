package com.processVisualisation.virtualKitchen.kitchen.service;

import com.processVisualisation.virtualKitchen.auth.event.UserRegisteredEvent;
import com.processVisualisation.virtualKitchen.auth.exception.AuthException;
import com.processVisualisation.virtualKitchen.auth.model.User;
import com.processVisualisation.virtualKitchen.auth.repository.UserRepository;
import com.processVisualisation.virtualKitchen.common.concurrent.KeyedLocks;
import com.processVisualisation.virtualKitchen.common.logging.FailureLogger;
import com.processVisualisation.virtualKitchen.kitchen.dto.KitchenRequestDTO;
import com.processVisualisation.virtualKitchen.kitchen.dto.KitchenResponseDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.util.List;

/**
 * Gives every user a default kitchen they own: when they sign up or, should that have failed, the first time they
 * open the app without one.
 */
@Component
public class DefaultKitchenProvisioner {

    private static final Logger log = LoggerFactory.getLogger(DefaultKitchenProvisioner.class);

    private final KitchenService kitchenService;
    private final UserRepository users;
    private final KeyedLocks locks = new KeyedLocks();

    public DefaultKitchenProvisioner(KitchenService kitchenService, UserRepository users) {
        this.kitchenService = kitchenService;
        this.users = users;
    }

    @EventListener
    public void onUserRegistered(UserRegisteredEvent event) {
        try {
            create(event.userId(), event.name());
        } catch (RuntimeException e) {
            // The account exists: signing up must not fail now. The kitchen is made when the user opens the app.
            FailureLogger.logFailure(log, "default_kitchen_not_created", e, "userId=" + event.userId());
        }
    }

    /** The user's kitchens, with a default one made for a user who has none. */
    public List<KitchenResponseDTO> kitchensOf(Long userId) {
        List<KitchenResponseDTO> kitchens = kitchenService.getByOwner(userId);
        if (!kitchens.isEmpty()) {
            return kitchens;
        }
        synchronized (locks.of(userId)) {
            kitchens = kitchenService.getByOwner(userId);
            if (!kitchens.isEmpty()) {
                return kitchens;
            }
            User user = users.findById(userId)
                    .orElseThrow(() -> new AuthException("This account no longer exists.", HttpStatus.UNAUTHORIZED));
            return List.of(create(userId, user.getName()));
        }
    }

    private KitchenResponseDTO create(Long userId, String userName) {
        KitchenRequestDTO kitchenRequest = new KitchenRequestDTO();
        kitchenRequest.setName(userName == null || userName.isBlank() ? "My Virtual Kitchen" : userName + "'s Virtual Kitchen");
        kitchenRequest.setOwnerId(userId);
        return kitchenService.create(kitchenRequest);
    }
}
