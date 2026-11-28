package com.processVisualisation.virtualKitchen.ai.platform.quality;

import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditReservation;
import com.processVisualisation.virtualKitchen.ai.platform.credit.CreditService;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelProperties;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelRegistry;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelTier;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A small model catalog with LOW / MEDIUM / HIGH levels for text and speech, and a balance-aware credit fake. */
public final class QualityTestFixtures {

    private QualityTestFixtures() {
    }

    public static AiModelRegistry models() {
        AiModelProperties properties = new AiModelProperties();
        properties.getModels().add(model("t-free", AiCapability.TEXT_TO_TEXT, ModelTier.OPEN_SOURCE, 0, null));
        properties.getModels().add(model("t-low", AiCapability.TEXT_TO_TEXT, ModelTier.PAID, 1, "t-free"));
        properties.getModels().add(model("t-low-alt", AiCapability.TEXT_TO_TEXT, ModelTier.PAID, 1, "t-free"));
        properties.getModels().add(model("t-med", AiCapability.TEXT_TO_TEXT, ModelTier.PAID, 2, "t-free"));
        properties.getModels().add(model("t-med-alt", AiCapability.TEXT_TO_TEXT, ModelTier.PAID, 2, "t-free"));
        properties.getModels().add(model("t-high", AiCapability.TEXT_TO_TEXT, ModelTier.PAID, 4, "t-free"));
        properties.getModels().add(model("t-spare", AiCapability.TEXT_TO_TEXT, ModelTier.PAID, 9, "t-free"));
        properties.getModels().add(model("s-free", AiCapability.TEXT_TO_SPEECH, ModelTier.OPEN_SOURCE, 0, null));
        properties.getModels().add(model("s-low", AiCapability.TEXT_TO_SPEECH, ModelTier.PAID, 1, "s-free"));
        properties.getModels().add(model("s-med", AiCapability.TEXT_TO_SPEECH, ModelTier.PAID, 1, "s-free"));
        properties.getModels().add(model("s-high", AiCapability.TEXT_TO_SPEECH, ModelTier.PAID, 1, "s-free"));
        properties.getDefaultModel().put("TEXT_TO_TEXT", "t-low");
        properties.getDefaultModel().put("TEXT_TO_SPEECH", "s-low");
        return new AiModelRegistry(properties);
    }

    /** Text: LOW 1 [t-low, t-low-alt], MEDIUM 2 [t-med, t-med-alt], HIGH 4 [t-high]; speech: 1 / 1 / 2. */
    public static QualityTierProperties tierProperties() {
        QualityTierProperties properties = new QualityTierProperties();
        seed(properties, AiCapability.TEXT_TO_TEXT, QualityLevel.LOW, 1, "t-low", "t-low-alt");
        seed(properties, AiCapability.TEXT_TO_TEXT, QualityLevel.MEDIUM, 2, "t-med", "t-med-alt");
        seed(properties, AiCapability.TEXT_TO_TEXT, QualityLevel.HIGH, 4, "t-high");
        seed(properties, AiCapability.TEXT_TO_SPEECH, QualityLevel.LOW, 1, "s-low");
        seed(properties, AiCapability.TEXT_TO_SPEECH, QualityLevel.MEDIUM, 1, "s-med");
        seed(properties, AiCapability.TEXT_TO_SPEECH, QualityLevel.HIGH, 2, "s-high");
        properties.getDefaultLevel().put(AiCapability.TEXT_TO_TEXT, QualityLevel.MEDIUM);
        properties.getDefaultLevel().put(AiCapability.TEXT_TO_SPEECH, QualityLevel.LOW);
        properties.setSpeechStepsPerCharge(5);
        return properties;
    }

    /**
     * A credit service mock that reserves only while {@code balance} covers the cost, and records every reserved
     * cost in {@code reserved}.
     */
    public static CreditService credits(AtomicInteger balance, List<Integer> reserved) {
        CreditService credits = mock(CreditService.class);
        when(credits.reserve(anyLong(), anyInt(), any(), anyString(), any(), any())).thenAnswer(invocation -> {
            int cost = invocation.getArgument(1);
            if (cost > balance.get()) {
                return Optional.empty();
            }
            balance.addAndGet(-cost);
            reserved.add(cost);
            return Optional.of(new CreditReservation("tx-" + reserved.size(), cost, invocation.getArgument(2),
                    invocation.getArgument(3), invocation.getArgument(4), invocation.getArgument(5)));
        });
        when(credits.reserve(anyLong(), anyInt(), any(), anyString())).thenAnswer(invocation -> {
            int cost = invocation.getArgument(1);
            if (cost > balance.get()) {
                return Optional.empty();
            }
            balance.addAndGet(-cost);
            reserved.add(cost);
            return Optional.of(new CreditReservation("tx-" + reserved.size(), cost, invocation.getArgument(2),
                    invocation.getArgument(3)));
        });
        return credits;
    }

    public static List<Integer> newLedger() {
        return new ArrayList<>();
    }

    private static void seed(QualityTierProperties properties, AiCapability capability, QualityLevel level, int cost,
                             String... models) {
        QualityTierProperties.Seed seed = new QualityTierProperties.Seed();
        seed.setCreditCost(cost);
        seed.setModels(List.of(models));
        properties.getTiers().computeIfAbsent(capability, c -> new java.util.EnumMap<>(QualityLevel.class)).put(level, seed);
    }

    static ModelDefinition model(String key, AiCapability capability, ModelTier tier, int cost, String fallback) {
        ModelDefinition model = new ModelDefinition();
        model.setKey(key);
        model.setCapability(capability);
        model.setTier(tier);
        model.setProviderBean("test");
        model.setProviderModelId(key + "-id");
        model.setCreditCost(cost);
        model.setFallbackModelKey(fallback);
        model.setEnabled(true);
        model.setUserSelectable(true);
        return model;
    }

    public static Optional<QualityTier> tier(QualityTierRegistry registry, AiCapability capability, QualityLevel level) {
        return registry.tier(capability, level);
    }
}
