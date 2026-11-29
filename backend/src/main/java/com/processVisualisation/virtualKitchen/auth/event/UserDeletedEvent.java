package com.processVisualisation.virtualKitchen.auth.event;

/**
 * Published by {@code UserService} after a user account is deleted, so features holding per-user data (for example
 * product analytics) can erase it without auth depending on them.
 *
 * @param userId the deleted user's id
 */
public record UserDeletedEvent(Long userId) {
}
