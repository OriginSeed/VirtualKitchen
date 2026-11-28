package com.processVisualisation.virtualKitchen.ai.platform.quality;

import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Admin-managed levels: what a level resolves to, and the edits that must be refused. */
class QualityTierRegistryTest {

    private AiModelRegistry models;
    private QualityTierRegistry registry;

    @BeforeEach
    void setUp() {
        models = QualityTestFixtures.models();
        registry = new QualityTierRegistry(models, QualityTestFixtures.tierProperties());
    }

    @Test
    void theSeedMakesTheFirstModelActiveAndTheRestItsFallbacks() {
        QualityTier low = registry.tier(AiCapability.TEXT_TO_TEXT, QualityLevel.LOW).orElseThrow();

        assertEquals("t-low", low.getActiveModelKey());
        assertEquals(List.of("t-low-alt"), low.getFallbackModelKeys());
        assertEquals(List.of("t-low", "t-low-alt"),
                registry.chainFor(AiCapability.TEXT_TO_TEXT, QualityLevel.LOW).stream().map(ModelDefinition::getKey).toList());
        assertEquals(2, registry.costFor(AiCapability.TEXT_TO_TEXT, QualityLevel.MEDIUM));
        assertEquals(QualityLevel.MEDIUM, registry.levelOf(AiCapability.TEXT_TO_TEXT, "t-med-alt").orElseThrow());
        assertEquals(QualityLevel.MEDIUM, registry.defaultLevel(AiCapability.TEXT_TO_TEXT));
        assertEquals(5, registry.speechStepsPerCharge());
    }

    @Test
    void anAdminCanMakeAFallbackActiveAndAddAModel() {
        QualityTier medium = registry.tier(AiCapability.TEXT_TO_TEXT, QualityLevel.MEDIUM).orElseThrow();
        medium.setModelKeys(List.of("t-med", "t-med-alt", "t-spare"));
        medium.setActiveModelKey("t-med-alt");
        medium.setFallbackModelKeys(List.of("t-spare", "t-med"));
        medium.setCreditCost(3);

        registry.apply(replace(medium), registry.settings());

        assertEquals(List.of("t-med-alt", "t-spare", "t-med"),
                registry.chainFor(AiCapability.TEXT_TO_TEXT, QualityLevel.MEDIUM).stream().map(ModelDefinition::getKey).toList());
        assertEquals(3, registry.costFor(AiCapability.TEXT_TO_TEXT, QualityLevel.MEDIUM));
    }

    @Test
    void aDisabledActiveModelIsSkippedAtRuntime() {
        models.apply(java.util.Map.of("t-low", m -> m.setEnabled(false)), java.util.Map.of("TEXT_TO_TEXT", "t-low-alt"));

        assertEquals(List.of("t-low-alt"),
                registry.chainFor(AiCapability.TEXT_TO_TEXT, QualityLevel.LOW).stream().map(ModelDefinition::getKey).toList());
    }

    @Test
    void theActiveModelMustBeOneOfTheLevelsModels() {
        QualityTier low = registry.tier(AiCapability.TEXT_TO_TEXT, QualityLevel.LOW).orElseThrow();
        low.setActiveModelKey("t-spare");

        assertRefused(low, "active model");
    }

    @Test
    void aFallbackMustBeOneOfTheLevelsModels() {
        QualityTier low = registry.tier(AiCapability.TEXT_TO_TEXT, QualityLevel.LOW).orElseThrow();
        low.setFallbackModelKeys(List.of("t-spare"));

        assertRefused(low, "fallback");
    }

    @Test
    void aModelCanBeInOnlyOneLevel() {
        QualityTier high = registry.tier(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH).orElseThrow();
        high.setModelKeys(List.of("t-high", "t-med"));

        assertRefused(high, "one level only");
    }

    @Test
    void aLevelNeedsAModelAndAPriceInRange() {
        QualityTier empty = registry.tier(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH).orElseThrow();
        empty.setModelKeys(List.of());
        empty.setActiveModelKey(null);
        assertRefused(empty, "at least one model");

        QualityTier free = registry.tier(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH).orElseThrow();
        free.setCreditCost(0);
        assertRefused(free, "credits");
    }

    @Test
    void aModelOfAnotherCapabilityIsRefused() {
        QualityTier high = registry.tier(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH).orElseThrow();
        high.setModelKeys(List.of("t-high", "s-low"));

        assertRefused(high, "is not a TEXT_TO_TEXT model");
    }

    @Test
    void aHigherLevelPricedBelowALowerOneIsOnlyAWarning() {
        QualityTier high = registry.tier(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH).orElseThrow();
        high.setCreditCost(1);

        List<String> warnings = registry.apply(replace(high), registry.settings());

        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("Text High"));
    }

    @Test
    void storedLevelsWithARemovedModelStillLoad() {
        List<QualityTier> stored = registry.all();
        QualityTier low = stored.stream().filter(t -> t.getId().equals("TEXT_TO_TEXT:LOW")).findFirst().orElseThrow();
        low.setModelKeys(new ArrayList<>(List.of("gone", "t-low-alt")));
        low.setActiveModelKey("gone");
        low.setFallbackModelKeys(new ArrayList<>(List.of("t-low-alt")));

        registry.load(stored, registry.settings());

        assertEquals("t-low-alt", registry.tier(AiCapability.TEXT_TO_TEXT, QualityLevel.LOW).orElseThrow().getActiveModelKey());
    }

    @Test
    void usedByFindsTheLevelHoldingAModel() {
        assertEquals("TEXT_TO_TEXT:MEDIUM", registry.usedBy("t-med-alt").orElseThrow().getId());
        assertTrue(registry.usedBy("t-spare").isEmpty());
    }

    private List<QualityTier> replace(QualityTier updated) {
        List<QualityTier> all = new ArrayList<>(registry.all().stream()
                .filter(t -> !t.getId().equals(updated.getId())).toList());
        all.add(updated);
        return all;
    }

    private void assertRefused(QualityTier updated, String messagePart) {
        int before = registry.costFor(updated.getCapability(), updated.getLevel());
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> registry.apply(replace(updated), registry.settings()));
        assertTrue(error.getMessage().contains(messagePart), error.getMessage());
        assertEquals(before, registry.costFor(updated.getCapability(), updated.getLevel()), "live levels unchanged");
    }
}
