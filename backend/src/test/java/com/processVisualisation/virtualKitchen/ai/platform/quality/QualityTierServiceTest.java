package com.processVisualisation.virtualKitchen.ai.platform.quality;

import com.processVisualisation.virtualKitchen.admin.config.RuntimeConfigService;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The configured levels seed Mongo once; after that admins own them. */
class QualityTierServiceTest {

    private QualityTierRepository tierRepository;
    private QualitySettingsRepository settingsRepository;
    private QualityTierRegistry registry;
    private RuntimeConfigService configService;
    private QualityTierService service;
    private AiModelRegistry models;
    private QualityTierProperties properties;

    @BeforeEach
    void setUp() {
        models = QualityTestFixtures.models();
        properties = QualityTestFixtures.tierProperties();
        registry = new QualityTierRegistry(models, properties);
        tierRepository = mock(QualityTierRepository.class);
        settingsRepository = mock(QualitySettingsRepository.class);
        configService = mock(RuntimeConfigService.class);
        when(settingsRepository.existsById(QualitySettings.GLOBAL)).thenReturn(true);
        when(settingsRepository.findById(QualitySettings.GLOBAL)).thenReturn(Optional.of(registry.settings()));
        service = new QualityTierService(tierRepository, settingsRepository, registry, models, configService,
                properties);
    }

    @Test
    void raisingTheSeedVersionReplacesStoredLevels() {
        QualityTier edited = registry.tier(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH).orElseThrow();
        edited.setCreditCost(7);
        when(tierRepository.count()).thenReturn(1L);
        properties.setSeedVersion(2);
        properties.setSpeechStepsPerCharge(0);
        List<QualityTier> saved = new ArrayList<>();
        when(tierRepository.saveAll(anyList())).thenAnswer(i -> {
            saved.addAll(i.getArgument(0));
            return saved;
        });
        when(tierRepository.findAll()).thenAnswer(i -> saved);
        when(settingsRepository.save(any(QualitySettings.class))).thenAnswer(i -> {
            when(settingsRepository.findById(QualitySettings.GLOBAL)).thenReturn(Optional.of(i.getArgument(0)));
            return i.getArgument(0);
        });

        service.loadAtStartup();

        verify(tierRepository).deleteAll();
        assertEquals(4, registry.costFor(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH));
        assertEquals(0, registry.speechStepsPerCharge());
        verify(settingsRepository).save(org.mockito.ArgumentMatchers.argThat(s -> Integer.valueOf(2).equals(s.getSeedVersion())));
    }

    @Test
    void detachingAModelPromotesTheNextOneAndRemovesEmptiedLevels() {
        service.detachModel("t-med", 99L);
        service.detachModel("t-high", 99L);

        assertEquals(List.of("t-med-alt"),
                registry.chainFor(AiCapability.TEXT_TO_TEXT, QualityLevel.MEDIUM).stream().map(m -> m.getKey()).toList());
        assertTrue(registry.tier(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH).isEmpty());
        verify(tierRepository).deleteAllById(List.of(QualityTier.idOf(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH)));
    }

    @Test
    void anEmptyCollectionIsSeededFromConfiguration() {
        when(tierRepository.count()).thenReturn(0L);
        when(tierRepository.findAll()).thenReturn(registry.all());

        service.loadAtStartup();

        verify(tierRepository).saveAll(anyList());
    }

    @Test
    void storedAdminEditsAreNeverOverwrittenBySeeding() {
        QualityTier edited = registry.tier(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH).orElseThrow();
        edited.setCreditCost(7);
        List<QualityTier> stored = new ArrayList<>(registry.all().stream()
                .filter(t -> !t.getId().equals(edited.getId())).toList());
        stored.add(edited);
        when(tierRepository.count()).thenReturn((long) stored.size());
        when(tierRepository.findAll()).thenReturn(stored);

        service.loadAtStartup();

        verify(tierRepository, never()).saveAll(anyList());
        assertEquals(7, registry.costFor(AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH));
    }

    @Test
    void anAdminEditIsValidatedStoredAndAudited() {
        service.updateTier(AiCapability.TEXT_TO_TEXT, QualityLevel.MEDIUM,
                new QualityTierService.TierRequest(3, List.of("t-med", "t-med-alt"), "t-med-alt", List.of("t-med")), 99L);

        verify(tierRepository).save(any(QualityTier.class));
        verify(configService).audit(eq("models"), eq("QUALITY_TIER_EDIT"), eq(99L), any(), any());
        assertEquals("t-med-alt", registry.chainFor(AiCapability.TEXT_TO_TEXT, QualityLevel.MEDIUM).get(0).getKey());
        assertEquals(3, registry.costFor(AiCapability.TEXT_TO_TEXT, QualityLevel.MEDIUM));
    }

    @Test
    void aModelDisabledInAnotherLevelDoesNotBlockEditingThisOne() {
        models.apply(Map.of("t-high", m -> m.setEnabled(false)), Map.of());

        service.updateTier(AiCapability.TEXT_TO_TEXT, QualityLevel.LOW,
                new QualityTierService.TierRequest(2, List.of("t-low", "t-low-alt"), "t-low", List.of("t-low-alt")), 99L);

        assertEquals(2, registry.costFor(AiCapability.TEXT_TO_TEXT, QualityLevel.LOW));
        // ...but the level whose active model is disabled can't be saved that way.
        assertThrows(IllegalArgumentException.class, () -> service.updateTier(AiCapability.TEXT_TO_TEXT,
                QualityLevel.HIGH, new QualityTierService.TierRequest(4, List.of("t-high"), "t-high", List.of()), 99L));
    }

    @Test
    void anInvalidEditStoresNothing() {
        assertThrows(IllegalArgumentException.class, () -> service.updateTier(AiCapability.TEXT_TO_TEXT,
                QualityLevel.MEDIUM, new QualityTierService.TierRequest(2, List.of("t-med"), "t-high", List.of()), 99L));

        verify(tierRepository, never()).save(any(QualityTier.class));
        assertEquals("t-med", registry.chainFor(AiCapability.TEXT_TO_TEXT, QualityLevel.MEDIUM).get(0).getKey());
    }

    @Test
    void settingsChangeTheDefaultLevelAndTheBatchSize() {
        service.updateSettings(new QualityTierService.SettingsRequest(
                Map.of(AiCapability.TEXT_TO_SPEECH, QualityLevel.HIGH), 3), 99L);

        assertEquals(QualityLevel.HIGH, registry.defaultLevel(AiCapability.TEXT_TO_SPEECH));
        assertEquals(3, registry.speechStepsPerCharge());
        verify(settingsRepository).save(any(QualitySettings.class));
    }
}
