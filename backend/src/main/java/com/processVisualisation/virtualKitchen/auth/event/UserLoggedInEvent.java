package com.processVisualisation.virtualKitchen.auth.event;

/**
 * Published by {@code AuthService} each time a user signs in successfully (password, Google, OTP or email
 * verification). Listeners must be cheap: they run on the sign-in request's thread.
 *
 * @param userId the signed-in user's id
 * @param method how they signed in: {@code password}, {@code google}, {@code login_otp} or {@code email_verification_otp}
 */
public record UserLoggedInEvent(Long userId, String method) {
}
