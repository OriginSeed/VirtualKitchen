package com.processVisualisation.virtualKitchen.analytics.consent;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConsentServiceTest {

    private static final String POLICY = "2026-11-29";

    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneOffset.UTC);
    private final ConsentService service = new ConsentService(mongo, POLICY, clock);

    private static UserConsent stored(boolean analytics, String policy) {
        UserConsent c = new UserConsent();
        c.setUserId(7L);
        c.setAnalytics(analytics);
        c.setPolicyVersion(policy);
        return c;
    }

    @Test
    void noChoiceMeansNoTracking() {
        when(mongo.findById(7L, UserConsent.class)).thenReturn(null);
        assertThat(service.analyticsAllowed(7L)).isFalse();
        assertThat(service.analyticsAllowed(null)).isFalse();
    }

    @Test
    void consentForAnOlderPolicyDoesNotCount() {
        when(mongo.findById(7L, UserConsent.class)).thenReturn(stored(true, "2025-01-01"));
        assertThat(service.analyticsAllowed(7L)).isFalse();
    }

    @Test
    void consentForTheCurrentPolicyCounts() {
        when(mongo.findById(7L, UserConsent.class)).thenReturn(stored(true, POLICY));
        assertThat(service.analyticsAllowed(7L)).isTrue();
    }

    @Test
    void lookupFailureMeansNoTracking() {
        when(mongo.findById(7L, UserConsent.class)).thenThrow(new RuntimeException("db down"));
        assertThat(service.analyticsAllowed(7L)).isFalse();
    }

    @Test
    void savingLogsTheChoiceAndRefreshesTheCacheWithoutARead() {
        service.save(7L, true, true, "banner");
        assertThat(service.analyticsAllowed(7L)).isTrue();
        verify(mongo, never()).findById(eq(7L), eq(UserConsent.class));

        service.save(7L, false, false, "settings");
        assertThat(service.analyticsAllowed(7L)).isFalse();

        ArgumentCaptor<Object> saves = ArgumentCaptor.forClass(Object.class);
        verify(mongo, org.mockito.Mockito.times(4)).save(saves.capture());
        assertThat(saves.getAllValues().stream()
                .filter(ConsentLogEntry.class::isInstance)
                .map(o -> ((ConsentLogEntry) o).isAnalytics()))
                .containsExactly(true, false);
    }

    @Test
    void replayNeedsAnalyticsAndUnknownSourcesBecomeSettings() {
        UserConsent saved = service.save(7L, false, true, "<script>");
        assertThat(saved.isReplay()).isFalse();
        assertThat(saved.getSource()).isEqualTo("settings");
        verify(mongo).save(any(UserConsent.class));
    }
}
