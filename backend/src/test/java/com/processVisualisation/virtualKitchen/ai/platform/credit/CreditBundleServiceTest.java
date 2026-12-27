package com.processVisualisation.virtualKitchen.ai.platform.credit;

import com.processVisualisation.virtualKitchen.ai.platform.preference.PreferredModelResolver;
import com.processVisualisation.virtualKitchen.ai.platform.preference.UserAiPreferences;
import com.processVisualisation.virtualKitchen.ai.platform.preference.UserAiPreferencesRepository;
import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityLevel;
import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityTestFixtures;
import com.processVisualisation.virtualKitchen.ai.platform.quality.QualityTierRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Narration is billed per batch of steps: one reservation up front, settled to what was actually generated. */
class CreditBundleServiceTest {

    private static final long USER = 7L;

    private UserAiPreferences stored;
    private PreferredModelResolver resolver;
    private AtomicInteger balance;
    private List<Integer> reserved;
    private CreditService credits;
    private MongoTemplate mongo;
    /** The one bundle document, as the fake Mongo holds it. */
    private final AtomicReference<CreditBundle> document = new AtomicReference<>();
    private CreditBundleService bundles;

    @BeforeEach
    void setUp() {
        AiModelRegistry models = QualityTestFixtures.models();
        QualityTierRegistry tiers = new QualityTierRegistry(models, QualityTestFixtures.tierProperties());
        stored = new UserAiPreferences();
        stored.setUserId(USER);
        UserAiPreferencesRepository repository = mock(UserAiPreferencesRepository.class);
        when(repository.findById(USER)).thenReturn(Optional.of(stored));
        resolver = new PreferredModelResolver(repository, models, tiers);
        balance = new AtomicInteger(100);
        reserved = new ArrayList<>();
        credits = QualityTestFixtures.credits(balance, reserved);

        mongo = mock(MongoTemplate.class);
        when(mongo.save(any(CreditBundle.class))).thenAnswer(invocation -> {
            document.set(invocation.getArgument(0));
            return invocation.getArgument(0);
        });
        // record(): $inc finished / charged on the OPEN bundle; settle(): flip OPEN to SETTLED once.
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(CreditBundle.class)))
                .thenAnswer(invocation -> {
                    CreditBundle bundle = document.get();
                    if (bundle == null || bundle.getStatus() != CreditBundle.Status.OPEN) {
                        return null;
                    }
                    Update update = invocation.getArgument(1);
                    org.bson.Document set = (org.bson.Document) update.getUpdateObject().get("$set");
                    if (set != null && set.containsKey("status")) {
                        bundle.setStatus(CreditBundle.Status.SETTLED);
                        return bundle;
                    }
                    org.bson.Document inc = (org.bson.Document) update.getUpdateObject().get("$inc");
                    bundle.setFinished(bundle.getFinished() + ((Number) inc.get("finished")).intValue());
                    bundle.setCharged(bundle.getCharged() + ((Number) inc.get("charged")).intValue());
                    return bundle;
                });
        bundles = new CreditBundleService(mongo, credits, resolver);
    }

    @Test
    void twelveStepsReserveThreeBatchesAndTwoFailuresRefundOne() {
        CreditBundle bundle = bundles.open(USER, AiCapability.TEXT_TO_SPEECH, 12).orElseThrow();

        assertEquals(List.of(3), reserved, "ceil(12 / 5) x 1 credit at LOW");
        assertEquals(QualityLevel.LOW, bundle.getQualityLevel());

        for (int step = 0; step < 12; step++) {
            bundles.record(bundle.getId(), step >= 2); // the first two steps fail
        }

        // 10 generated -> ceil(10 / 5) = 2 batches kept, 1 refunded.
        verify(credits).settle(eq(USER), any(CreditReservation.class), eq(2), eq("bundle:" + bundle.getId()));
        assertEquals(CreditBundle.Status.SETTLED, document.get().getStatus());
    }

    @Test
    void aFixedPriceIsReserved_andOnlyWhatWorkedIsPaid() {
        com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition model =
                new com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition();
        model.setKey("telugu-tts");
        model.setCapability(AiCapability.TEXT_TO_SPEECH);

        CreditBundle bundle = bundles.openFixed(USER, model, 12, 3, 3).orElseThrow();
        assertEquals(List.of(3), reserved);
        for (int step = 0; step < 12; step++) {
            bundles.record(bundle.getId(), step < 4);
        }
        verify(credits).settle(eq(USER), any(CreditReservation.class), eq(2), eq("bundle:" + bundle.getId()));

        balance.set(2);
        assertTrue(bundles.openFixed(USER, model, 12, 3, 3).isEmpty());

        balance.set(0);
        CreditBundle free = bundles.openFixed(USER, model, 1, 0, 0).orElseThrow();
        bundles.record(free.getId(), true);
        verify(credits).settle(eq(USER), any(CreditReservation.class), eq(0), eq("bundle:" + free.getId()));
    }

    @Test
    void creditsAreHandedBackWhenTheBundleCannotBeSaved() {
        when(mongo.save(any(CreditBundle.class))).thenThrow(new IllegalStateException("database away"));

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> bundles.open(USER, AiCapability.TEXT_TO_SPEECH, 12));

        verify(credits).release(eq(USER), any(CreditReservation.class), any(), any());
    }

    @Test
    void aBundleWhoseChargeFailedStaysOpenForTheNextSweep() {
        CreditBundle bundle = bundles.open(USER, AiCapability.TEXT_TO_SPEECH, 1).orElseThrow();
        org.mockito.Mockito.doThrow(new IllegalStateException("database away")).when(credits).settle(any(), any(), anyInt(), any());

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> bundles.record(bundle.getId(), true));

        assertEquals(CreditBundle.Status.OPEN, document.get().getStatus());
    }

    @Test
    void nothingIsSettledUntilEveryStepReportsBack() {
        CreditBundle bundle = bundles.open(USER, AiCapability.TEXT_TO_SPEECH, 3).orElseThrow();

        bundles.record(bundle.getId(), true);
        bundles.record(bundle.getId(), true);

        verify(credits, never()).settle(any(), any(), anyInt(), any());
    }

    @Test
    void aHigherLevelChargesItsPricePerBatch() {
        resolver.saveLevels(USER, Map.of(AiCapability.TEXT_TO_SPEECH, QualityLevel.HIGH));

        bundles.open(USER, AiCapability.TEXT_TO_SPEECH, 6).orElseThrow();

        assertEquals(List.of(4), reserved, "ceil(6 / 5) x 2 credits at HIGH");
    }

    @Test
    void shortCreditsStepTheBundleDownALevel() {
        resolver.saveLevels(USER, Map.of(AiCapability.TEXT_TO_SPEECH, QualityLevel.HIGH));
        balance.set(2);

        CreditBundle bundle = bundles.open(USER, AiCapability.TEXT_TO_SPEECH, 6).orElseThrow();

        assertEquals(QualityLevel.MEDIUM, bundle.getQualityLevel());
        assertEquals(List.of(2), reserved);
    }

    @Test
    void anAdminsPinnedModelIsNotBundled() {
        stored.getAdminModelKeys().put("TEXT_TO_SPEECH", "s-high");

        assertTrue(bundles.open(USER, AiCapability.TEXT_TO_SPEECH, 6).isEmpty());
        assertTrue(reserved.isEmpty());
    }

    @Test
    void creditsAreWholeBatchesRoundedUp() {
        assertEquals(0, CreditBundle.creditsFor(0, 5, 2));
        assertEquals(2, CreditBundle.creditsFor(1, 5, 2));
        assertEquals(2, CreditBundle.creditsFor(5, 5, 2));
        assertEquals(4, CreditBundle.creditsFor(6, 5, 2));
        assertEquals(12, CreditBundle.creditsFor(12, 1, 1));
        // 0 steps per charge: one charge covers the whole recipe.
        assertEquals(1, CreditBundle.creditsFor(40, 0, 1));
        assertEquals(0, CreditBundle.creditsFor(0, 0, 1));
    }
}
