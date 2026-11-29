package com.processVisualisation.virtualKitchen.recipe.service;

import com.processVisualisation.virtualKitchen.common.persistence.SequenceGeneratorService;
import com.processVisualisation.virtualKitchen.recipe.dto.CreateRecipeVersionRequestDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeDetailResponseDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeVersionSummaryDTO;
import com.processVisualisation.virtualKitchen.recipe.event.RecipeCopiedEvent;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
import com.processVisualisation.virtualKitchen.recipe.mapper.RecipeTemplateMapper;
import com.processVisualisation.virtualKitchen.recipe.model.NutritionInfo;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeIngredient;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import com.processVisualisation.virtualKitchen.recipe.validation.ProcessValidationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link RecipeVersionService} over an in-memory recipe store. {@link ProcessService} and
 * {@link RecipeTemplateService} are mocked: their own copy and MAIN-process logic is covered by their tests.
 */
class RecipeVersionServiceTest {

    private static final Long OWNER_ID = 1L;
    private static final Long OTHER_USER_ID = 2L;

    private final Map<Long, RecipeTemplate> store = new HashMap<>();
    private final AtomicLong ids = new AtomicLong(100);

    private ProcessService processService;
    private RecipeTemplateService recipeTemplateService;
    private ApplicationEventPublisher eventPublisher;
    private RecipeVersionService service;

    @BeforeEach
    void setUp() {
        RecipeTemplateRepository repo = mock(RecipeTemplateRepository.class);
        when(repo.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(store.get(inv.<Long>getArgument(0))));
        when(repo.save(any())).thenAnswer(inv -> {
            RecipeTemplate recipe = inv.getArgument(0);
            store.put(recipe.getId(), recipe);
            return recipe;
        });
        doAnswer(inv -> store.remove(inv.<Long>getArgument(0))).when(repo).deleteById(anyLong());
        when(repo.linkMainProcessIfUnset(anyLong(), anyLong())).thenAnswer(inv -> {
            RecipeTemplate recipe = store.get(inv.<Long>getArgument(0));
            if (recipe == null || recipe.getMainProcessId() != null) return 0L;
            recipe.setMainProcessId(inv.getArgument(1));
            return 1L;
        });
        RecipeRepoStubs.stubVersionQueries(repo, store);

        SequenceGeneratorService seq = mock(SequenceGeneratorService.class);
        when(seq.generateSequence(anyString())).thenAnswer(inv -> ids.incrementAndGet());

        processService = mock(ProcessService.class);
        when(processService.copyAllToRecipe(anyLong(), anyLong()))
                .thenAnswer(inv -> new RecipeProcessCopyResult(Map.of(10L, 20L), 20L, Map.of()));
        recipeTemplateService = mock(RecipeTemplateService.class);
        eventPublisher = mock(ApplicationEventPublisher.class);

        service = new RecipeVersionService(repo, new RecipeTemplateMapper(), seq, processService,
                recipeTemplateService, eventPublisher);
    }

    @Test
    void createFromLatest_copiesTheNewestVersion_asANonMainVersion() {
        Long first = seedLegacyRecipe(Visibility.PUBLIC);
        RecipeDetailResponseDTO v2 = service.create(first, OWNER_ID, request(CreateRecipeVersionRequestDTO.Source.EMPTY, null));
        store.get(v2.getId()).setDescription("v2 description");

        RecipeDetailResponseDTO v3 = service.create(first, OWNER_ID, request(CreateRecipeVersionRequestDTO.Source.LATEST, "Spicier"));

        assertEquals(3, v3.getVersionNumber());
        assertEquals(first, v3.getVersionGroupId());
        assertEquals(v2.getId(), v3.getCreatedFromVersionId(), "copied from the newest version, not the one asked on");
        assertEquals("v2 description", v3.getDescription());
        assertEquals("Spicier", v3.getVersionLabel());
        assertFalse(v3.getPrimaryVersion());
        assertEquals(Visibility.PUBLIC, v3.getVisibility(), "visibility is shared by the group");
        assertEquals(20L, v3.getMainProcessId());
        verify(processService).copyAllToRecipe(v2.getId(), v3.getId());
        verify(eventPublisher).publishEvent(any(RecipeCopiedEvent.class));
    }

    @Test
    void createFromThisVersion_copiesContentIndependently() {
        Long first = seedLegacyRecipe(Visibility.PRIVATE);
        RecipeTemplate source = store.get(first);
        RecipeIngredient onion = new RecipeIngredient();
        onion.setIngredientId(7L);
        onion.setQuantity(2.0);
        source.setIngredients(new java.util.ArrayList<>(List.of(onion)));
        NutritionInfo nutrition = new NutritionInfo();
        nutrition.setServings(4);
        source.setNutrition(nutrition);
        source.setPreparationNotes("Wash everything");
        service.create(first, OWNER_ID, request(CreateRecipeVersionRequestDTO.Source.EMPTY, null));

        RecipeDetailResponseDTO copy = service.create(first, OWNER_ID, request(CreateRecipeVersionRequestDTO.Source.THIS_VERSION, null));

        RecipeTemplate stored = store.get(copy.getId());
        assertEquals(3, copy.getVersionNumber());
        assertEquals(first, copy.getCreatedFromVersionId());
        assertEquals(1, stored.getIngredients().size());
        assertNotSame(onion, stored.getIngredients().get(0), "ingredients are deep-copied");
        assertNotSame(nutrition, stored.getNutrition());
        assertEquals(4, stored.getNutrition().getServings());
        assertEquals("Wash everything", stored.getPreparationNotes());
        verify(processService).copyAllToRecipe(first, copy.getId());
    }

    @Test
    void createEmpty_keepsBasics_andStartsAnEmptyMainProcess() {
        Long first = seedLegacyRecipe(Visibility.PRIVATE);
        RecipeTemplate source = store.get(first);
        source.setDescription("Basic soup");
        source.setPreparationNotes("Notes");
        source.setNutrition(new NutritionInfo());
        RecipeIngredient salt = new RecipeIngredient();
        salt.setIngredientId(3L);
        source.setIngredients(new java.util.ArrayList<>(List.of(salt)));

        RecipeDetailResponseDTO empty = service.create(first, OWNER_ID, request(CreateRecipeVersionRequestDTO.Source.EMPTY, " "));

        RecipeTemplate stored = store.get(empty.getId());
        assertEquals("Basic soup", stored.getDescription());
        assertEquals(1, stored.getIngredients().size());
        assertNull(stored.getPreparationNotes());
        assertNull(stored.getNutrition());
        assertNull(stored.getCreatedFromVersionId());
        assertNull(stored.getVersionLabel(), "a blank label is no label");
        verify(recipeTemplateService).createMainProcess(empty.getId(), OWNER_ID);
        verify(processService, never()).copyAllToRecipe(anyLong(), anyLong());
    }

    @Test
    void create_stampsALegacyFirstVersion() {
        Long first = seedLegacyRecipe(Visibility.PRIVATE);

        service.create(first, OWNER_ID, request(CreateRecipeVersionRequestDTO.Source.EMPTY, null));

        RecipeTemplate stamped = store.get(first);
        assertEquals(first, stamped.getVersionGroupId());
        assertEquals(1, stamped.getVersionNumber());
        assertTrue(stamped.getPrimaryVersion());
    }

    @Test
    void create_versionNumbersKeepIncreasing_evenAfterADelete() {
        Long first = seedLegacyRecipe(Visibility.PRIVATE);
        Long v2 = service.create(first, OWNER_ID, request(CreateRecipeVersionRequestDTO.Source.EMPTY, null)).getId();
        Long v3 = service.create(first, OWNER_ID, request(CreateRecipeVersionRequestDTO.Source.EMPTY, null)).getId();
        service.delete(v2, OWNER_ID);

        RecipeDetailResponseDTO v4 = service.create(v3, OWNER_ID, request(CreateRecipeVersionRequestDTO.Source.EMPTY, null));

        assertEquals(4, v4.getVersionNumber());
    }

    @Test
    void create_failedProcessCopy_removesTheNewVersion() {
        Long first = seedLegacyRecipe(Visibility.PRIVATE);
        when(processService.copyAllToRecipe(anyLong(), anyLong())).thenThrow(new ProcessValidationException("bad"));

        assertThrows(ProcessValidationException.class,
                () -> service.create(first, OWNER_ID, request(CreateRecipeVersionRequestDTO.Source.LATEST, null)));

        assertEquals(1, store.size());
    }

    @Test
    void create_nonOwner_isRejected() {
        Long first = seedLegacyRecipe(Visibility.PUBLIC);

        assertThrows(RecipeAccessDeniedException.class,
                () -> service.create(first, OTHER_USER_ID, request(CreateRecipeVersionRequestDTO.Source.LATEST, null)));
    }

    @Test
    void setPrimary_leavesExactlyOneMainVersion() {
        Long first = seedLegacyRecipe(Visibility.PRIVATE);
        Long v2 = service.create(first, OWNER_ID, request(CreateRecipeVersionRequestDTO.Source.EMPTY, null)).getId();

        List<RecipeVersionSummaryDTO> versions = service.setPrimary(v2, OWNER_ID);

        assertEquals(List.of(false, true), versions.stream().map(RecipeVersionSummaryDTO::getPrimaryVersion).toList());
        assertFalse(store.get(first).isPrimary());
        assertTrue(store.get(v2).isPrimary());
    }

    @Test
    void list_ownerSeesAllVersions_othersOnlyTheMainOne() {
        Long first = seedLegacyRecipe(Visibility.PUBLIC);
        Long v2 = service.create(first, OWNER_ID, request(CreateRecipeVersionRequestDTO.Source.EMPTY, null)).getId();

        assertEquals(List.of(first, v2), service.list(v2, OWNER_ID).stream().map(RecipeVersionSummaryDTO::getId).toList());
        assertEquals(List.of(first), service.list(first, OTHER_USER_ID).stream().map(RecipeVersionSummaryDTO::getId).toList());
        assertThrows(RecipeAccessDeniedException.class, () -> service.list(v2, OTHER_USER_ID));
    }

    @Test
    void delete_mainVersion_promotesTheNewestRemaining() {
        Long first = seedLegacyRecipe(Visibility.PRIVATE);
        Long v2 = service.create(first, OWNER_ID, request(CreateRecipeVersionRequestDTO.Source.EMPTY, null)).getId();
        Long v3 = service.create(first, OWNER_ID, request(CreateRecipeVersionRequestDTO.Source.EMPTY, null)).getId();

        List<RecipeVersionSummaryDTO> remaining = service.delete(first, OWNER_ID);

        assertEquals(List.of(v2, v3), remaining.stream().map(RecipeVersionSummaryDTO::getId).toList());
        assertFalse(store.containsKey(first));
        assertTrue(store.get(v3).isPrimary());
        assertFalse(store.get(v2).isPrimary());
        verify(processService).deleteAllForRecipe(first);
    }

    @Test
    void delete_onlyVersion_isRefused() {
        Long first = seedLegacyRecipe(Visibility.PRIVATE);

        assertThrows(IllegalArgumentException.class, () -> service.delete(first, OWNER_ID));
        assertTrue(store.containsKey(first));
        verify(processService, never()).deleteAllForRecipe(eq(first));
    }

    @Test
    void rename_setsAndClearsTheLabel() {
        Long first = seedLegacyRecipe(Visibility.PRIVATE);

        assertEquals("Less salt", service.rename(first, OWNER_ID, "  Less salt ").getVersionLabel());
        assertNull(service.rename(first, OWNER_ID, "").getVersionLabel());
    }

    /** A recipe written before versioning: no version fields stored. */
    private Long seedLegacyRecipe(Visibility visibility) {
        long id = ids.incrementAndGet();
        RecipeTemplate recipe = new RecipeTemplate();
        recipe.setId(id);
        recipe.setName("Soup");
        recipe.setCreatedBy(OWNER_ID);
        recipe.setVisibility(visibility);
        store.put(id, recipe);
        return id;
    }

    private static CreateRecipeVersionRequestDTO request(CreateRecipeVersionRequestDTO.Source source, String label) {
        CreateRecipeVersionRequestDTO request = new CreateRecipeVersionRequestDTO();
        request.setSource(source);
        request.setLabel(label);
        return request;
    }
}
