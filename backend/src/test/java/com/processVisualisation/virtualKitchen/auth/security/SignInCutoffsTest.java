package com.processVisualisation.virtualKitchen.auth.security;

import com.processVisualisation.virtualKitchen.auth.model.User;
import com.processVisualisation.virtualKitchen.auth.model.UserType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A password reset ends the sign-ins that were made before it. */
class SignInCutoffsTest {

    private static final long DAY_MS = 86_400_000;

    private final MongoTemplate mongoTemplate = mock(MongoTemplate.class);
    private final SignInCutoffs cutoffs = new SignInCutoffs(mongoTemplate, DAY_MS);

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void onlyEarlierSignInsOfThatUserEnd() {
        Instant reset = Instant.parse("2026-12-26T10:00:00.700Z");
        cutoffs.endBefore(5L, reset);

        assertThat(cutoffs.isValid(5L, Instant.parse("2026-12-26T09:59:59Z"))).isFalse();
        // Signing in right after the reset: tokens carry whole seconds.
        assertThat(cutoffs.isValid(5L, Instant.parse("2026-12-26T10:00:00Z"))).isTrue();
        assertThat(cutoffs.isValid(6L, Instant.parse("2026-12-26T09:00:00Z"))).isTrue();
    }

    @Test
    void resetsMadeOnAnotherServerAreRead_andADatabaseProblemChangesNothing() {
        User user = new User();
        user.setId(5L);
        user.setSignInsValidFrom(Instant.now());
        when(mongoTemplate.find(any(Query.class), eq(User.class))).thenReturn(List.of(user))
                .thenThrow(new IllegalStateException("database away"));

        cutoffs.refresh();
        assertThatCode(cutoffs::refresh).doesNotThrowAnyException();

        assertThat(cutoffs.isValid(5L, Instant.now().minusSeconds(60))).isFalse();
    }

    @Test
    void aRefusedTokenLeavesTheRequestSignedOut() throws Exception {
        JwtService jwt = new JwtService("a-test-secret-that-is-long-enough-for-hmac", DAY_MS);
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwt);
        filter.setSignInCutoffs(cutoffs);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + jwt.generateToken(5L, "cook@example.test", UserType.USER));

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).isEqualTo(5L);

        SecurityContextHolder.clearContext();
        cutoffs.endBefore(5L, Instant.now().plusSeconds(5));
        MockHttpServletRequest again = new MockHttpServletRequest();
        again.addHeader("Authorization", request.getHeader("Authorization"));
        filter.doFilter(again, new MockHttpServletResponse(), new MockFilterChain());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
