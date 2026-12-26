package com.processVisualisation.virtualKitchen.ai.assistant.profile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HealthProfileServiceTest {

    private UserHealthProfileRepository repository;
    private HealthProfileService service;
    private UserHealthProfile stored;

    @BeforeEach
    void setUp() {
        repository = mock(UserHealthProfileRepository.class);
        when(repository.findById(5L)).thenAnswer(inv -> Optional.ofNullable(stored));
        when(repository.save(any())).thenAnswer(inv -> stored = inv.getArgument(0));
        service = new HealthProfileService(repository);
    }

    @Test
    void save_cleansListsAndKeepsLabels() {
        UserHealthProfile saved = service.save(5L, new HealthProfileService.UpdateRequest(" Vegan ",
                List.of("Peanuts", " peanuts ", "", "tree  nuts"), null, List.of("High protein"), 1800, "  no coriander ", null, null));

        assertThat(saved.getDietPattern()).isEqualTo("vegan");
        assertThat(saved.getAllergies()).containsExactly("Peanuts", "tree nuts");
        assertThat(saved.getConditions()).isEmpty();
        assertThat(saved.getNotes()).isEqualTo("no coriander");
        assertThat(saved.isUseInAi()).isTrue();
        assertThat(HealthProfileService.promptSummary(saved))
                .contains("- Diet: vegan").contains("- Allergies / must avoid: Peanuts, tree nuts")
                .contains("- Daily calorie target: 1800 kcal").doesNotContain("Health conditions");
    }

    @Test
    void save_keepsWhatTheUserDidNotChange() {
        service.save(5L, req("vegan", List.of("Peanuts"), 1800));

        UserHealthProfile saved = service.save(5L, new HealthProfileService.UpdateRequest(null, List.of(), null,
                List.of("High protein"), null, null, null, List.of("goals")));

        assertThat(saved.getGoals()).containsExactly("High protein");
        assertThat(saved.getAllergies()).containsExactly("Peanuts");
        assertThat(saved.getDietPattern()).isEqualTo("vegan");
        assertThat(saved.getDailyCalorieTarget()).isEqualTo(1800);
    }

    @Test
    void save_rejectsBadValues() {
        assertThatThrownBy(() -> service.save(5L, req("carnivore", List.of(), null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.save(5L, req(null, List.of(), 200)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.save(5L, req(null, Collections.nCopies(1, "x".repeat(61)), null)))
                .isInstanceOf(IllegalArgumentException.class);
        List<String> many = java.util.stream.IntStream.range(0, 16).mapToObj(i -> "item" + i).toList();
        assertThatThrownBy(() -> service.save(5L, req(null, many, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void forAi_isEmptyWhenOffOrBlank() {
        assertThat(service.forAi(5L)).isEmpty();
        service.save(5L, req(null, List.of(), null));
        assertThat(service.forAi(5L)).isEmpty();
        service.save(5L, req("keto", List.of(), null));
        assertThat(service.forAi(5L)).isPresent();
        service.save(5L, new HealthProfileService.UpdateRequest("keto", null, null, null, null, null, false, null));
        assertThat(service.forAi(5L)).isEmpty();
    }

    private static HealthProfileService.UpdateRequest req(String diet, List<String> allergies, Integer kcal) {
        return new HealthProfileService.UpdateRequest(diet, allergies, null, null, kcal, null, true, null);
    }
}
