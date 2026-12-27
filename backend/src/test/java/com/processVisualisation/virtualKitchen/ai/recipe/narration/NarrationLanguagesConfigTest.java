package com.processVisualisation.virtualKitchen.ai.recipe.narration;

import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiModelProperties;
import com.processVisualisation.virtualKitchen.ai.platform.registry.ModelDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.PropertiesPropertySourceLoader;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;

/** The shipped settings of Cook mode's other voices, read as the app reads them (without starting it). */
class NarrationLanguagesConfigTest {

    private NarrationProperties narration;
    private AiModelProperties models;

    @BeforeEach
    void readTheShippedFiles() throws Exception {
        StandardEnvironment environment = new StandardEnvironment();
        MutablePropertySources sources = environment.getPropertySources();
        sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        new PropertiesPropertySourceLoader().load("providers", new ClassPathResource("config/ai-providers.properties")).forEach(sources::addLast);
        new YamlPropertySourceLoader().load("models", new ClassPathResource("config/ai-models.yml")).forEach(sources::addLast);
        Binder binder = Binder.get(environment);
        narration = binder.bind("ai.narration", NarrationProperties.class).get();
        models = binder.bind("ai", AiModelProperties.class).get();
    }

    @Test
    void eachLanguageHasItsOwnModel_askedTheWayThatWasHeardToWork() {
        assertThat(modelOf("te").getProviderBean()).isEqualTo("geminiTtsProvider");
        assertThat(modelOf("te").getProviderModelId()).isEqualTo("gemini-3.8-flash-lite-tts");
        assertThat(modelOf("te").getOptions()).containsEntry("voice", "Kore").containsEntry("language-code", "te-IN");
        assertThat(modelOf("hi").getProviderBean()).isEqualTo("deepInfraTtsProvider");
        assertThat(modelOf("hi").getProviderModelId()).isEqualTo("ResembleAI/chatterbox-multilingual");
        assertThat(modelOf("hi").getOptions()).containsOnlyKeys("language-id").containsEntry("language-id", "hi");
    }

    @Test
    void prices() {
        NarrationProperties.Language telugu = narration.getLanguages().get("te");
        assertThat(new int[]{telugu.creditsFor(0), telugu.creditsFor(1), telugu.creditsFor(3), telugu.creditsFor(4), telugu.creditsFor(9),
                telugu.creditsFor(25)}).containsExactly(0, 1, 1, 2, 3, 3);
        NarrationProperties.Language hindi = narration.getLanguages().get("hi");
        assertThat(new int[]{hindi.creditsFor(3), hindi.creditsFor(4), hindi.creditsFor(25)}).containsExactly(0, 1, 1);
    }

    private ModelDefinition modelOf(String language) {
        String key = narration.getLanguages().get(language).getModel();
        ModelDefinition model = models.getModels().stream().filter(each -> key.equals(each.getKey())).findFirst().orElseThrow();
        assertThat(model.isEnabled()).isTrue();
        assertThat(model.isUserSelectable()).isFalse();
        assertThat(model.getCapability()).isEqualTo(AiCapability.TEXT_TO_SPEECH);
        return model;
    }
}
