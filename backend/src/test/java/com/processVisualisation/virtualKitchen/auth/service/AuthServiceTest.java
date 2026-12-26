package com.processVisualisation.virtualKitchen.auth.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import com.processVisualisation.virtualKitchen.auth.dto.GoogleAuthRequestDTO;
import com.processVisualisation.virtualKitchen.auth.dto.LoginRequestDTO;
import com.processVisualisation.virtualKitchen.auth.dto.ResetPasswordRequestDTO;
import com.processVisualisation.virtualKitchen.auth.dto.SignupRequestDTO;
import com.processVisualisation.virtualKitchen.auth.dto.VerifyOtpRequestDTO;
import com.processVisualisation.virtualKitchen.auth.exception.AuthException;
import com.processVisualisation.virtualKitchen.auth.mapper.UserMapper;
import com.processVisualisation.virtualKitchen.auth.model.AuthProvider;
import com.processVisualisation.virtualKitchen.auth.model.OtpPurpose;
import com.processVisualisation.virtualKitchen.auth.model.User;
import com.processVisualisation.virtualKitchen.auth.model.UserType;
import com.processVisualisation.virtualKitchen.auth.repository.UserRepository;
import com.processVisualisation.virtualKitchen.auth.security.JwtService;
import com.processVisualisation.virtualKitchen.auth.security.SignInCutoffs;
import com.processVisualisation.virtualKitchen.common.logging.LogCapture;
import com.processVisualisation.virtualKitchen.common.persistence.SequenceGeneratorService;
import com.processVisualisation.virtualKitchen.common.web.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The audit lines {@link AuthService} writes for sign-in: ids and reason codes only, never the email or password. */
class AuthServiceTest {

    private static final String EMAIL = "cook@example.test";
    private static final String PASSWORD = "s3cret-pass";

    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final JwtService jwt = mock(JwtService.class);
    private final OtpService otpService = mock(OtpService.class);
    private final UserUpdates updates = mock(UserUpdates.class);
    private final SignInCutoffs cutoffs = mock(SignInCutoffs.class);
    private final GoogleTokenVerifierService google = mock(GoogleTokenVerifierService.class);
    private final AuthService service = new AuthService(users, updates, cutoffs, mock(SequenceGeneratorService.class),
            new UserMapper(), encoder, jwt, otpService, google,
            mock(ApplicationEventPublisher.class), new AdminAllowlist(""));

    @Test
    void wrongPassword_logsLoginFailedWithReasonCodeAndNoEmail() {
        seedUser(true);
        when(encoder.matches(anyString(), anyString())).thenReturn(false);

        try (LogCapture logs = LogCapture.of(AuthService.class)) {
            assertThrows(AuthException.class, () -> service.login(login()));

            List<ILoggingEvent> failed = logs.events("auth_login_failed");
            assertThat(failed).hasSize(1);
            assertThat(failed.get(0).getLevel()).isEqualTo(Level.WARN);
            assertThat(failed.get(0).getFormattedMessage())
                    .contains("reason=bad_credentials")
                    .contains("userId=5");
            assertNoCredentials(logs);
            assertThat(logs.events("auth_login_succeeded")).isEmpty();
        }
    }

    @Test
    void unknownAccount_logsLoginFailedWithoutTheEmail() {
        when(users.findByEmail(EMAIL)).thenReturn(Optional.empty());

        try (LogCapture logs = LogCapture.of(AuthService.class)) {
            assertThrows(AuthException.class, () -> service.login(login()));

            List<ILoggingEvent> failed = logs.events("auth_login_failed");
            assertThat(failed).hasSize(1);
            assertThat(failed.get(0).getLevel()).isEqualTo(Level.WARN);
            assertThat(failed.get(0).getFormattedMessage()).contains("reason=unknown_account");
            assertNoCredentials(logs);
        }
    }

    @Test
    void correctPassword_logsLoginSucceededWithUserIdOnly() {
        seedUser(true);
        when(encoder.matches(anyString(), anyString())).thenReturn(true);
        when(jwt.generateToken(any(), any(), any())).thenReturn("token");

        try (LogCapture logs = LogCapture.of(AuthService.class)) {
            service.login(login());

            List<ILoggingEvent> succeeded = logs.events("auth_login_succeeded");
            assertThat(succeeded).hasSize(1);
            assertThat(succeeded.get(0).getLevel()).isEqualTo(Level.INFO);
            assertThat(succeeded.get(0).getFormattedMessage()).contains("userId=5").contains("method=password");
            assertNoCredentials(logs);
        }
    }

    @Test
    void unverifiedLogin_keeps403AndMessage_andCarriesEmailNotVerifiedCode() {
        seedUser(false);
        when(encoder.matches(anyString(), anyString())).thenReturn(true);

        AuthException error = assertThrows(AuthException.class, () -> service.login(login()));

        assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(error.getMessage()).isEqualTo("Please verify your email before signing in");
        assertThat(error.getCode()).isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
    }

    @Test
    void signupForUnverifiedLocalAccount_keeps409_andCarriesEmailNotVerifiedCode() {
        seedUser(false);

        AuthException error = assertThrows(AuthException.class, () -> service.signup(signup()));

        assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(error.getMessage()).isEqualTo("An account with this email already exists");
        assertThat(error.getCode()).isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
    }

    @Test
    void signupForVerifiedAccount_staysAPlainConflict() {
        seedUser(true);

        AuthException error = assertThrows(AuthException.class, () -> service.signup(signup()));

        assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(error.getCode()).isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void sendEmailVerificationOtp_forUnverifiedAccount_sendsANewCode() {
        seedUser(false);

        service.sendEmailVerificationOtp(EMAIL);

        verify(otpService).generateAndSendOtp(EMAIL, OtpPurpose.EMAIL_VERIFICATION);
    }

    @Test
    void signingUpTwiceAtOnce_isAConflictLikeAnyOther() {
        User other = new User();
        other.setEmail(EMAIL);
        when(users.findByEmail(EMAIL)).thenReturn(Optional.empty(), Optional.of(other));
        when(users.save(any())).thenThrow(new DuplicateKeyException("dup"));

        AuthException error = assertThrows(AuthException.class, () -> service.signup(signup()));

        assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(error.getCode()).isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
    }

    @Test
    void verifyingTheEmail_keepsThePasswordOfWhoeverHasTheMailbox() {
        User user = seedUser(false);
        when(updates.verifyEmail(any(), any())).thenReturn(user);
        when(encoder.encode(PASSWORD)).thenReturn("theirs");
        VerifyOtpRequestDTO request = codeRequest("123456");
        request.setPassword(PASSWORD);

        when(encoder.matches(PASSWORD, "hash")).thenReturn(true);
        service.verifyEmailOtp(request);
        verify(updates).verifyEmail(5L, null);

        // The account was made with a password someone else chose.
        when(encoder.matches(PASSWORD, "hash")).thenReturn(false);
        service.verifyEmailOtp(request);
        verify(updates).verifyEmail(5L, "theirs");
    }

    @Test
    void googleSignIn_endsThePasswordOfAnAddressNobodyVerified() {
        User user = seedUser(false);
        when(google.verify("id-token")).thenReturn(new GoogleUserInfo("g1", EMAIL, "Cook"));
        when(updates.linkGoogle(any(), any(), anyBoolean())).thenReturn(user);
        GoogleAuthRequestDTO request = new GoogleAuthRequestDTO();
        request.setIdToken("id-token");

        service.googleAuth(request);
        verify(updates).linkGoogle(5L, "g1", true);

        user.setEmailVerified(true);
        service.googleAuth(request);
        verify(updates).linkGoogle(5L, "g1", false);
    }

    @Test
    void firstGoogleSignInOnTwoDevicesAtOnce_usesOneAccount() {
        User made = new User();
        made.setId(9L);
        made.setEmail(EMAIL);
        made.setGoogleId("g1");
        made.setEmailVerified(true);
        when(google.verify("id-token")).thenReturn(new GoogleUserInfo("g1", EMAIL, "Cook"));
        when(users.findByEmail(EMAIL)).thenReturn(Optional.empty(), Optional.of(made));
        when(users.save(any())).thenThrow(new DuplicateKeyException("dup"));
        GoogleAuthRequestDTO request = new GoogleAuthRequestDTO();
        request.setIdToken("id-token");

        assertThat(service.googleAuth(request).getUser().getId()).isEqualTo(9L);
    }

    @Test
    void codeSignIn_dropsThePasswordOnlyWhenTheAddressWasUnverified() {
        User user = seedUser(false);
        when(updates.verifyEmailAndDropPassword(5L)).thenReturn(user);

        service.verifyLoginOtp(codeRequest("123456"));
        verify(updates).verifyEmailAndDropPassword(5L);

        user.setEmailVerified(true);
        service.verifyLoginOtp(codeRequest("123456"));
        verify(updates, times(1)).verifyEmailAndDropPassword(any());
    }

    @Test
    void aNewPasswordNeedsTheTokenFromTheCode_andEndsOtherSignIns() {
        seedUser(true);
        when(encoder.encode("new-password")).thenReturn("new-hash");
        ResetPasswordRequestDTO request = new ResetPasswordRequestDTO();
        request.setEmail(EMAIL);
        request.setResetToken("permit");
        request.setNewPassword("new-password");
        request.setConfirmNewPassword("new-password");
        doThrow(new AuthException("Please verify your code first", HttpStatus.BAD_REQUEST))
                .doNothing().when(otpService).consumeVerified(EMAIL, OtpPurpose.PASSWORD_RESET, "permit");

        assertThrows(AuthException.class, () -> service.resetPassword(request));
        verify(updates, never()).resetPassword(any(), any(), any());

        service.resetPassword(request);
        verify(updates).resetPassword(eq(5L), eq("new-hash"), any());
        verify(cutoffs).endBefore(eq(5L), any());
    }

    private static VerifyOtpRequestDTO codeRequest(String code) {
        VerifyOtpRequestDTO request = new VerifyOtpRequestDTO();
        request.setEmail(EMAIL);
        request.setOtp(code);
        return request;
    }

    private static SignupRequestDTO signup() {
        SignupRequestDTO request = new SignupRequestDTO();
        request.setName("Cook");
        request.setEmail(EMAIL);
        request.setPassword(PASSWORD);
        request.setConfirmPassword(PASSWORD);
        return request;
    }

    private void assertNoCredentials(LogCapture logs) {
        String all = logs.allMessages();
        assertThat(all).doesNotContain(EMAIL).doesNotContain("example.test").doesNotContain(PASSWORD);
    }

    private User seedUser(boolean verified) {
        User user = new User();
        user.setId(5L);
        user.setEmail(EMAIL);
        user.setPasswordHash("hash");
        user.setEmailVerified(verified);
        user.setUserType(UserType.USER);
        user.setAuthProvider(AuthProvider.LOCAL);
        when(users.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        return user;
    }

    private static LoginRequestDTO login() {
        LoginRequestDTO request = new LoginRequestDTO();
        request.setEmail(EMAIL);
        request.setPassword(PASSWORD);
        return request;
    }
}
