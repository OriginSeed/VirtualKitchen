package com.processVisualisation.virtualKitchen.ai.platform.queue;

import com.processVisualisation.virtualKitchen.ai.platform.artifact.AiArtifactService;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditReservation;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditService;
import com.processVisualisation.virtualKitchen.ai.platform.preference.PreferredModelResolver;
import com.processVisualisation.virtualKitchen.ai.platform.preference.UserAiPreferences;
import com.processVisualisation.virtualKitchen.ai.platform.preference.UserAiPreferencesRepository;
import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityTestFixtures;
import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityTierRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.routing.FallbackReason;
import com.processVisualisation.virtualKitchen.ai.platform.routing.ModelSelectionService;
import com.processVisualisation.virtualKitchen.ai.provider.exception.AiCommunicationException;
import com.processVisualisation.virtualKitchen.ai.provider.exception.AiInvalidResponseException;
import com.processVisualisation.virtualKitchen.common.concurrent.ThreadPoolTaskPool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A quality level's fallbacks serve a request, at the same price, when the active model's provider fails. */
class AiRequestQueueServiceFailoverTest {

    private static final long USER = 7L;

    private List<Integer> reserved;
    private CreditService credits;
    private AiRequestQueueService queue;

    @BeforeEach
    void setUp() {
        AiModelRegistry models = QualityTestFixtures.models();
        QualityTierRegistry tiers = new QualityTierRegistry(models, QualityTestFixtures.tierProperties());
        UserAiPreferences stored = new UserAiPreferences();
        stored.setUserId(USER);
        UserAiPreferencesRepository repository = mock(UserAiPreferencesRepository.class);
        when(repository.findById(USER)).thenReturn(Optional.of(stored));
        PreferredModelResolver resolver = new PreferredModelResolver(repository, models, tiers);
        reserved = new ArrayList<>();
        credits = QualityTestFixtures.credits(new AtomicInteger(100), reserved);

        AiRequestJobRepository jobs = mock(AiRequestJobRepository.class);
        when(jobs.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        queue = new AiRequestQueueService(jobs, new ModelSelectionService(models, credits, resolver), credits,
                new ThreadPoolTaskPool(1, "test-ai-text"), new AiQueueProperties(), new AiRequestProperties(),
                mock(AiArtifactService.class), models);
        queue.setSleeper(ms -> { });
    }

    @Test
    void aFailingProviderMovesToTheLevelsNextModelUnderTheSameReservation() {
        List<String> tried = new ArrayList<>();

        AiRequestOutcome<String> outcome = queue.executeInline(USER, AiCapability.TEXT_TO_TEXT, null, null,
                "test", "1", current -> {
                    tried.add(current.model().getKey());
                    if (current.model().getKey().equals("t-med")) {
                        throw new AiCommunicationException("provider down");
                    }
                    return "ok";
                });

        assertEquals("ok", outcome.value());
        assertEquals("t-med-alt", outcome.selection().model().getKey());
        assertEquals(FallbackReason.PROVIDER_FAILURE, outcome.selection().fallbackReason());
        assertEquals(List.of("t-med", "t-med", "t-med-alt"), tried, "one transient retry, then the fallback");
        assertEquals(List.of(2), reserved, "charged once, at the level's price");
        verify(credits).consume(eq(USER), any(CreditReservation.class), any(), any());
        verify(credits, never()).release(any(), any(), any(), any());
    }

    @Test
    void whenTheWholeLevelFailsTheCreditsAreReleased() {
        assertThrows(AiCommunicationException.class, () -> queue.executeInline(USER, AiCapability.TEXT_TO_TEXT, null,
                null, "test", "1", current -> {
                    throw new AiCommunicationException("everything is down");
                }));

        verify(credits).release(eq(USER), any(CreditReservation.class), any(), any());
        verify(credits, never()).consume(any(), any(), any(), any());
    }

    @Test
    void aRejectedOutputDoesNotFailOver() {
        List<String> tried = new ArrayList<>();

        assertThrows(AiInvalidResponseException.class, () -> queue.executeInline(USER, AiCapability.TEXT_TO_TEXT,
                null, null, "test", "1", current -> {
                    tried.add(current.model().getKey());
                    throw new AiInvalidResponseException("bad json");
                }));

        assertEquals(List.of("t-med"), tried);
    }
}
