package com.processVisualisation.virtualKitchen.ai.platform.quality;

import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditBundleScope;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditService;
import com.processVisualisation.virtualKitchen.ai.platform.preference.AiRunModels;
import com.processVisualisation.virtualKitchen.ai.platform.preference.PreferredModelResolver;
import com.processVisualisation.virtualKitchen.ai.platform.preference.UserAiPreferences;
import com.processVisualisation.virtualKitchen.ai.platform.preference.UserAiPreferencesRepository;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.routing.FallbackReason;
import com.processVisualisation.virtualKitchen.ai.platform.routing.ModelSelectionOutcome;
import com.processVisualisation.virtualKitchen.ai.platform.routing.ModelSelectionService;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.RecipeAiWorkflowEstimator;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.RecipeAiWorkflowProperties;
import com.processVisualisation.virtualKitchen.ai.recipe.workflow.model.RecipeAiTaskType;
import com.processVisualisation.virtualKitchen.auth.exception.AuthException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Users choose a level; the level's price is charged, its models run in order, and short credits step down. */
class QualityLevelSelectionTest {

    private static final long USER = 7L;

    private AiModelRegistry models;
    private QualityTierRegistry tiers;
    private UserAiPreferences stored;
    private PreferredModelResolver resolver;
    private AtomicInteger balance;
    private List<Integer> reserved;
    private CreditService credits;
    private ModelSelectionService selection;

    @BeforeEach
    void setUp() {
        models = QualityTestFixtures.models();
        tiers = new QualityTierRegistry(models, QualityTestFixtures.tierProperties());
        stored = new UserAiPreferences();
        stored.setUserId(USER);
        UserAiPreferencesRepository repository = mock(UserAiPreferencesRepository.class);
        when(repository.findById(USER)).thenAnswer(invocation -> Optional.of(stored));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        resolver = new PreferredModelResolver(repository, models, tiers);
        balance = new AtomicInteger(100);
        reserved = new ArrayList<>();
        credits = QualityTestFixtures.credits(balance, reserved);
        selection = new ModelSelectionService(models, credits, resolver);
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    // ---- resolution -------------------------------------------------------------------------------------------

    @Test
    void withoutAChoiceTheDefaultLevelIsCharged() {
        ModelSelectionOutcome outcome = selection.select(USER, AiCapability.TEXT_TO_TEXT, null);

        assertEquals("t-med", outcome.model().getKey());
        assertEquals(QualityLevel.MEDIUM, outcome.servedLevel());
        assertEquals(List.of(2), reserved);
        assertEquals(List.of("t-med-alt"), outcome.failover().stream().map(m -> m.getKey()).toList());
        verify(credits).reserve(eq(USER), eq(2), eq(AiCapability.TEXT_TO_TEXT), eq("t-med"), any(),
                eq(QualityLevel.MEDIUM));
    }

    @Test
    void aSavedLevelRunsAndIsCharged() {
        resolver.saveLevels(USER, Map.of(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH));

        ModelSelectionOutcome outcome = selection.select(USER, AiCapability.TEXT_TO_TEXT, null);

        assertEquals("t-high", outcome.model().getKey());
        assertEquals(List.of(4), reserved);
        assertEquals("HIGH", stored.getModelKeys().get("TEXT_TO_TEXT"));
    }

    @Test
    void aRunLevelBeatsTheSavedOne() {
        resolver.saveLevels(USER, Map.of(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH));

        try (AiRunModels.Scope ignored = AiRunModels.open(Map.of("TEXT_TO_TEXT", "LOW"))) {
            assertEquals("t-low", selection.select(USER, AiCapability.TEXT_TO_TEXT, null).model().getKey());
        }
        assertEquals(List.of(1), reserved);
    }

    @Test
    void aModelKeySavedBeforeLevelsExistedReadsAsItsLevel() {
        stored.getModelKeys().put("TEXT_TO_TEXT", "t-low-alt"); // legacy per-model choice

        ModelSelectionOutcome outcome = selection.select(USER, AiCapability.TEXT_TO_TEXT, null);

        assertEquals(QualityLevel.LOW, outcome.servedLevel());
        assertEquals("t-low", outcome.model().getKey(), "the level's active model, not the old pick");
        assertEquals(QualityLevel.LOW, resolver.savedLevel(USER, AiCapability.TEXT_TO_TEXT).orElseThrow());
    }

    @Test
    void anAdminsPinnedModelRunsAtItsOwnPrice() {
        stored.getAdminModelKeys().put("TEXT_TO_TEXT", "t-spare");

        ModelSelectionOutcome outcome = selection.select(USER, AiCapability.TEXT_TO_TEXT, null);

        assertEquals("t-spare", outcome.model().getKey());
        assertNull(outcome.servedLevel());
        assertEquals(List.of(9), reserved);
    }

    @Test
    void aLevelWithEveryModelDisabledUsesTheNextLowerLevel() {
        models.apply(Map.of("t-high", m -> m.setEnabled(false)), Map.of());
        resolver.saveLevels(USER, Map.of(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH));

        ModelSelectionOutcome outcome = selection.select(USER, AiCapability.TEXT_TO_TEXT, null);

        assertEquals("t-med", outcome.model().getKey());
        assertEquals(List.of(2), reserved);
    }

    // ---- credits ----------------------------------------------------------------------------------------------

    @Test
    void shortCreditsStepDownALevelAtATime() {
        resolver.saveLevels(USER, Map.of(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH));
        balance.set(3);

        ModelSelectionOutcome outcome = selection.select(USER, AiCapability.TEXT_TO_TEXT, null);

        assertEquals(QualityLevel.HIGH, outcome.requestedLevel());
        assertEquals(QualityLevel.MEDIUM, outcome.servedLevel());
        assertTrue(outcome.usedFallback());
        assertEquals(FallbackReason.INSUFFICIENT_CREDITS, outcome.fallbackReason());
        assertEquals(List.of(2), reserved);
    }

    @Test
    void withNoCreditsAtAllTheFreeFallbackRuns() {
        balance.set(0);

        ModelSelectionOutcome outcome = selection.select(USER, AiCapability.TEXT_TO_TEXT, null);

        assertEquals("t-free", outcome.model().getKey());
        assertNull(outcome.reservation());
        assertTrue(reserved.isEmpty());
    }

    @Test
    void insideACreditBundleNothingIsReservedPerRequest() {
        try (CreditBundleScope.Scope ignored = CreditBundleScope.open(AiCapability.TEXT_TO_SPEECH, "bundle-1");
             AiRunModels.Scope pinned = AiRunModels.open(Map.of("TEXT_TO_SPEECH", "MEDIUM"))) {
            ModelSelectionOutcome outcome = selection.select(USER, AiCapability.TEXT_TO_SPEECH, null);
            assertEquals("s-med", outcome.model().getKey());
            assertNull(outcome.reservation());
        }
        assertTrue(reserved.isEmpty());
    }

    // ---- run choices ------------------------------------------------------------------------------------------

    @Test
    void anyoneMayPickALevelForARun() {
        assertEquals(Map.of("TEXT_TO_TEXT", "HIGH"), resolver.validateRunChoices(Map.of("TEXT_TO_TEXT", "HIGH", "TEXT_TO_IMAGE", "")));
    }

    @Test
    void onlyAdminsMayPickASpecificModel() {
        assertThrows(AuthException.class, () -> resolver.validateRunChoices(Map.of("TEXT_TO_TEXT", "t-spare")));

        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "1", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        assertEquals(Map.of("TEXT_TO_TEXT", "t-spare"), resolver.validateRunChoices(Map.of("TEXT_TO_TEXT", "t-spare")));
    }

    // ---- estimates --------------------------------------------------------------------------------------------

    @Test
    void narrationIsEstimatedPerBatchOfSteps() {
        RecipeAiWorkflowEstimator estimator = new RecipeAiWorkflowEstimator(models, new RecipeAiWorkflowProperties(), resolver);

        var estimate = estimator.estimate(USER, List.of(RecipeAiTaskType.NARRATION, RecipeAiTaskType.PROCESS),
                RecipeAiWorkflowEstimator.StepCounts.exact(0, 12));

        assertEquals(3 + 2, estimate.getMaxCredits(), "12 steps / 5 per charge = 3 x 1, plus one MEDIUM text call");
        assertFalse(estimate.getTasks().isEmpty());
    }
}
