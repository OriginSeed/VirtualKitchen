package com.processVisualisation.virtualKitchen.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Inbound payload for verifying a one-time passcode, carrying the target
 * email address and the OTP code submitted by the user. Reused across the
 * email-verification, login-OTP, and password-reset-OTP endpoints.
 */
@Data
public class VerifyOtpRequestDTO {

    @Email
    @NotBlank(message = "Email is required")
    private String email;

    @NotBlank(message = "OTP is required")
    private String otp;

    /**
     * Email verification only: the password typed when signing up. The account may have been created with someone
     * else's password; whoever has the mailbox decides.
     */
    @Size(max = 200)
    private String password;
}
