package com.processVisualisation.virtualKitchen.recipe.service;

import com.processVisualisation.virtualKitchen.common.persistence.SequenceGeneratorService;
import com.processVisualisation.virtualKitchen.recipe.dto.NutritionInfoDTO;
import com.processVisualisation.virtualKitchen.recipe.event.RecipeVisibilityChangedEvent;
import com.processVisualisation.virtualKitchen.recipe.dto.ProcessRequestDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.ProcessResponseDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeDetailResponseDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeIngredientDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeTemplateRequestDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeTemplateResponseDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeTemplateUpdateDTO;
import com.processVisualisation.virtualKitchen.recipe.event.RecipeCopiedEvent;
import com.processVisualisation.virtualKitchen.recipe.event.RecipeDeletedEvent;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
import com.processVisualisation.virtualKitchen.recipe.mapper.RecipeTemplateMapper;
import com.processVisualisation.virtualKitchen.recipe.model.NutritionInfo;
import com.processVisualisation.virtualKitchen.recipe.model.ProcessType;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeIngredient;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import com.processVisualisation.virtualKitchen.recipe.nutrition.RecipeNutritionInputsChangedEvent;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import com.processVisualisation.virtualKitchen.recipe.validation.ProcessValidationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Persists recipe templates via
 * RecipeTemplateRepository, enforces ownership (via requireOwner) on mutating operations,
 * and, when a public template is copied to a user library via copyToUser, deep-clones the
 * template's ingredients, nutrition and Process documents onto the new template so the copy is fully independent of the original. Maps between entities and
 * DTOs via RecipeTemplateMapper.
 */
@Service
public class RecipeTemplateService {

    private static final Logger log = LoggerFactory.getLogger(RecipeTemplateService.class);

    @Autowired
    private RecipeTemplateRepository repo;

    @Autowired
    private RecipeTemplateMapper mapper;

    @Autowired
    private SequenceGeneratorService seq;

    @Autowired
    private ProcessService processService;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    /**
     * One lock per recipe for {@link #createMainProcess}: concurrent calls for the same recipe (a page opened twice
     * at once) run one after another, so the second finds the first's MAIN process instead of briefly inserting a
     * duplicate that a reader could load before it is cleaned up.
     */
    private final ConcurrentHashMap<Long, Object> mainProcessLocks = new ConcurrentHashMap<>();

    /** One lock per user for creating and copying recipes, so a request sent twice at once makes one recipe. */
    private final ConcurrentHashMap<Long, Object> creationLocks = new ConcurrentHashMap<>();

    /** Copying the same recipe again within this time is a repeated click or a retry, not a second copy. */
    private static final Duration REPEATED_COPY = Duration.ofMinutes(10);

    /**
     * Creates and persists a new recipe template, assigning it a new sequence-generated id.
     *
     * @param dto the template details to persist
     * @return the created template
     */
    public RecipeTemplateResponseDTO create(RecipeTemplateRequestDTO dto){
        String requestId = dto.getClientRequestId();
        if (requestId == null || requestId.isBlank() || dto.getCreatedBy() == null) {
            return createNow(dto);
        }
        // The same request again (a second click, or a retry after the answer was lost) gets the recipe it made.
        synchronized (creationLocks.computeIfAbsent(dto.getCreatedBy(), id -> new Object())) {
            Optional<RecipeTemplate> existing = repo.findFirstByCreatedByAndClientRequestId(dto.getCreatedBy(), requestId);
            if (existing.isPresent()) {
                log.info("event=recipe_create_repeated recipeId={} userId={}", existing.get().getId(), dto.getCreatedBy());
                return mapper.toDTO(existing.get());
            }
            return createNow(dto);
        }
    }

    private RecipeTemplateResponseDTO createNow(RecipeTemplateRequestDTO dto) {
        RecipeTemplate pt = mapper.toEntity(dto);
        pt.setId(seq.generateSequence(RecipeTemplate.SEQUENCE_NAME));
        pt.setClientRequestId(dto.getClientRequestId());
        startVersionGroup(pt);
        RecipeTemplate saved = repo.save(pt);
        log.info("event=recipe_created recipeId={} userId={} visibility={} ingredientCount={}",
                saved.getId(), saved.getCreatedBy(), saved.getVisibility(), sizeOf(saved.getIngredients()));
        return mapper.toDTO(saved);
    }

    /**
     * Retrieves a single recipe template by id.
     *
     * @param id the id of the template to fetch
     * @param requestingUserId the caller (from the verified JWT)
     * @return the matching template
     * @throws java.util.NoSuchElementException if no template exists with the given id
     * @throws RecipeAccessDeniedException if the template is private and not the caller's
     */
    public RecipeTemplateResponseDTO get(Long id, Long requestingUserId){
        // Same rule as the detail view: the owner always, anyone else only while it is public.
        return mapper.toDTO(requireAccessible(id, requestingUserId));
    }

    /**
     * Retrieves the recipes owned by a given user: each recipe once, as its main version, with how many
     * versions it has.
     *
     * @param userId the id of the owning user to filter by
     * @return the main version of each recipe created by that user
     */
    public List<RecipeTemplateResponseDTO> getByUser(Long userId){
        List<RecipeTemplate> recipes = repo.findPrimaryByCreatedBy(userId);
        Map<Long, Long> versionCounts = versionCounts(recipes);
        return recipes.stream()
                .map(recipe -> {
                    RecipeTemplateResponseDTO dto = mapper.toDTO(recipe);
                    dto.setVersionCount(versionCounts.getOrDefault(recipe.groupId(), 1L).intValue());
                    return dto;
                })
                .collect(Collectors.toList());
    }

    /** How many versions each listed recipe's group has, in one query. */
    private Map<Long, Long> versionCounts(List<RecipeTemplate> recipes) {
        if (recipes.isEmpty()) {
            return Map.of();
        }
        Set<Long> groupIds = recipes.stream().map(RecipeTemplate::groupId).collect(Collectors.toSet());
        return repo.findGroupIdsIn(groupIds).stream()
                .collect(Collectors.groupingBy(RecipeTemplate::groupId, Collectors.counting()));
    }

    /**
     * Retrieves all publicly visible recipe templates that were not created by the given user: the main version
     * of each, since other users never see an owner's other versions.
     *
     * @param userId the id of the user to exclude as owner
     * @return the matching public templates owned by other users
     */
    public List<RecipeTemplateResponseDTO> getGlobalRecipes(Long userId){
        return repo.findPrimaryByVisibilityAndCreatedByNot(Visibility.PUBLIC, userId)
                .stream()
                .map(mapper::toDTO)
                .collect(Collectors.toList());
    }

    /**
     * Updates the name and description of a recipe template, after verifying the requesting
     * user owns it. A null value is left as it is, so a page that was open for a while doesn't put an old description
     * back when only the name was changed.
     *
     * @param id     the id of the template to update
     * @param userId the id of the user requesting the update, used for ownership verification
     * @param dto    the new name/description values; null for one that didn't change
     * @return the updated template
     * @throws java.util.NoSuchElementException if no template exists with the given id
     * @throws RecipeAccessDeniedException if userId does not own the template
     */
    public RecipeTemplateResponseDTO update(Long id, Long userId, RecipeTemplateUpdateDTO dto){
        RecipeTemplate pt = repo.findById(id).orElseThrow();
        requireOwner(pt, userId);
        if (dto.getName() != null && dto.getName().isBlank()) {
            throw new IllegalArgumentException("Give your recipe a name.");
        }
        boolean renamed = dto.getName() != null && !java.util.Objects.equals(pt.getName(), dto.getName());
        Map<String, Object> changes = new LinkedHashMap<>();
        if (dto.getName() != null) {
            changes.put("name", dto.getName());
        }
        if (dto.getDescription() != null) {
            changes.put("description", dto.getDescription());
        }
        RecipeTemplate saved;
        synchronized (RecipeLocks.forVersions(pt.groupId())) {
            saved = change(id, userId, changes);
            if (renamed) {
                // The name belongs to the recipe, not to one version: every version shows it.
                repo.setGroupName(saved.groupId(), saved.getName());
            }
        }
        log.info("event=recipe_updated recipeId={} userId={} renamed={}", saved.getId(), userId, renamed);
        return mapper.toDTO(saved);
    }

    /**
     * Sets a recipe's default preparation guidance, after verifying the requesting user owns it. Blank text
     * goes back to the application's default.
     *
     * @param id     the id of the recipe
     * @param userId the id of the user requesting the change, used for ownership verification
     * @param notes  the new guidance; null or blank for the default
     * @return the updated recipe detail
     * @throws java.util.NoSuchElementException if no template exists with the given id
     * @throws RecipeAccessDeniedException if userId does not own the template
     */
    public RecipeDetailResponseDTO updatePreparationNotes(Long id, Long userId, String notes) {
        requireOwner(repo.findById(id).orElseThrow(), userId);
        RecipeTemplate saved = change(id, userId, field("preparationNotes", textOrNull(notes)));
        log.info("event=recipe_preparation_notes_updated recipeId={} userId={} reset={} length={}",
                saved.getId(), userId, saved.getPreparationNotes() == null,
                saved.getPreparationNotes() == null ? 0 : saved.getPreparationNotes().length());
        return mapper.toDetailDTO(saved);
    }

    /**
     * Sets the owner's tips for people cooking a recipe ("Chef's notes"), after verifying the requesting user
     * owns it. Blank text removes them.
     *
     * @param id     the id of the recipe
     * @param userId the id of the user requesting the change, used for ownership verification
     * @param notes  the new tips; null or blank to remove them
     * @return the updated recipe detail
     * @throws java.util.NoSuchElementException if no template exists with the given id
     * @throws RecipeAccessDeniedException if userId does not own the template
     */
    public RecipeDetailResponseDTO updateOwnerNotes(Long id, Long userId, String notes) {
        requireOwner(repo.findById(id).orElseThrow(), userId);
        RecipeTemplate saved = change(id, userId, field("ownerNotes", textOrNull(notes)));
        log.info("event=recipe_owner_notes_updated recipeId={} userId={} cleared={} length={}",
                saved.getId(), userId, saved.getOwnerNotes() == null,
                saved.getOwnerNotes() == null ? 0 : saved.getOwnerNotes().length());
        return mapper.toDetailDTO(saved);
    }

    /**
     * Writes only {@code fields} of the recipe (null removes one). Never the whole document: see
     * {@code RecipeTemplateUpdates}.
     */
    private RecipeTemplate change(Long id, Long ownerId, Map<String, Object> fields) {
        return repo.setFields(id, ownerId, fields)
                .orElseThrow(() -> new NoSuchElementException("Recipe not found: " + id));
    }

    /** One changed field; the value may be null, which {@code Map.of} doesn't allow. */
    private static Map<String, Object> field(String name, Object value) {
        return java.util.Collections.singletonMap(name, value);
    }

    private static String textOrNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    /**
     * Deletes a whole recipe — every one of its versions and their processes — after verifying the requesting
     * user owns it. (Deleting a single version is {@code RecipeVersionService.delete}.)
     *
     * @param id     the id of any version of the recipe to delete
     * @param userId the id of the user requesting the deletion, used for ownership verification
     * @throws java.util.NoSuchElementException if no template exists with the given id
     * @throws RecipeAccessDeniedException if userId does not own the template
     */
    public void delete(Long id, Long userId){
        RecipeTemplate pt = repo.findById(id).orElseThrow();
        requireOwner(pt, userId);
        List<Long> deleted = new ArrayList<>();
        synchronized (RecipeLocks.forVersions(pt.groupId())) {
            repo.findGroup(pt.groupId()).forEach(version -> deleted.add(version.getId()));
            if (!deleted.contains(id)) {
                deleted.add(id);
            }
            // The recipe first: steps left behind by a failure are invisible, a recipe without its steps is a dead
            // entry in the list that can't even be opened.
            deleted.forEach(repo::deleteById);
        }
        deleted.forEach(this::deleteProcessesQuietly);
        eventPublisher.publishEvent(new RecipeDeletedEvent(List.copyOf(deleted), userId));
        log.info("event=recipe_deleted recipeId={} userId={} versionCount={}", id, userId, deleted.size());
    }

    private void deleteProcessesQuietly(Long recipeId) {
        try {
            processService.deleteAllForRecipe(recipeId);
        } catch (DataAccessException e) {
            log.warn("event=recipe_processes_left_behind recipeId={} errorType={}", recipeId, e.getClass().getSimpleName());
        }
    }

    /**
     * Updates the visibility (e.g. private/public) of a recipe template, after verifying the
     * requesting user owns it.
     *
     * @param id         the id of the template to update
     * @param userId     the id of the user requesting the update, used for ownership verification
     * @param visibility the new visibility value
     * @return the updated template
     * @throws java.util.NoSuchElementException if no template exists with the given id
     * @throws RecipeAccessDeniedException if userId does not own the template
     */
    public RecipeTemplateResponseDTO updateVisibility(Long id, Long userId, Visibility visibility){
        RecipeTemplate pt = repo.findById(id).orElseThrow();
        requireOwner(pt, userId);
        Visibility previous = pt.getVisibility();
        RecipeTemplate saved;
        synchronized (RecipeLocks.forVersions(pt.groupId())) {
            saved = change(id, userId, field("visibility", visibility));
            // Visibility belongs to the recipe, not to one version (others still only ever see the main version).
            repo.setGroupVisibility(saved.groupId(), visibility);
        }
        eventPublisher.publishEvent(new RecipeVisibilityChangedEvent(saved.groupId(), visibility));
        log.info("event=recipe_visibility_changed recipeId={} userId={} fromVisibility={} visibility={}",
                saved.getId(), userId, previous, saved.getVisibility());
        return mapper.toDTO(saved);
    }

    /**
     * Copies a publicly visible recipe template into a new private template owned by the given
     * user, as a complete, independent copy: its ingredients and nutrition, every Process
     * document (MAIN and every SUBPROCESS, with process ids and Action On subprocess references
     * remapped to the copies — see {@link ProcessService#copyAllToRecipe}) with the copy's
     * mainProcessId pointing at the copied MAIN. Asked again within a few minutes (a second click, another tab, or
     * a retry after the answer was lost), it returns the copy already made.
     *
     * @param id     the id of the public template to copy
     * @param userId the id of the user the copy will be owned by
     * @return the newly created copy
     * @throws java.util.NoSuchElementException if no template exists with the given id
     * @throws RecipeAccessDeniedException if the source template is not Visibility.PUBLIC
     */
    public RecipeTemplateResponseDTO copyToUser(Long id, Long userId){
        RecipeTemplate original = repo.findById(id).orElseThrow();

        // Only the main version of a public recipe is visible to other users, so only it can be copied.
        if (original.getVisibility() != Visibility.PUBLIC || !original.isPrimary()) {
            throw new RecipeAccessDeniedException("Only public recipes can be added to My Recipes");
        }
        synchronized (creationLocks.computeIfAbsent(userId, key -> new Object())) {
            Optional<RecipeTemplate> justCopied = repo
                    .findFirstByCreatedByAndCopiedFromRecipeIdOrderByCreatedAtDesc(userId, id)
                    .filter(copy -> copy.getCreatedAt() != null
                            && copy.getCreatedAt().isAfter(LocalDateTime.now().minus(REPEATED_COPY)));
            if (justCopied.isPresent()) {
                log.info("event=recipe_copy_repeated sourceRecipeId={} recipeId={} userId={}", id, justCopied.get().getId(), userId);
                return mapper.toDTO(justCopied.get());
            }
            return copyNow(original, userId);
        }
    }

    private RecipeTemplateResponseDTO copyNow(RecipeTemplate original, Long userId) {
        // The copy is a new recipe of its own (its own version group) holding just the copied version.
        RecipeTemplate copy = new RecipeTemplate();
        copy.setId(seq.generateSequence(RecipeTemplate.SEQUENCE_NAME));
        startVersionGroup(copy);
        copy.setName(original.getName());
        copy.setDescription(original.getDescription());
        copy.setCreatedBy(userId);
        copy.setVisibility(Visibility.PRIVATE);
        copy.setCopiedFromRecipeId(original.getId());
        copy.setIngredients(cloneIngredients(original.getIngredients()));
        copy.setNutrition(cloneNutrition(original.getNutrition()));
        copy.setPreparationNotes(original.getPreparationNotes());

        // The steps first and the recipe last: it shows up in the list complete, or not at all.
        RecipeProcessCopyResult processCopy;
        RecipeTemplate saved;
        try {
            processCopy = processService.copyAllToRecipe(original.getId(), copy.getId());
            copy.setMainProcessId(processCopy.mainProcessId());
            saved = repo.save(copy);
        } catch (RuntimeException e) {
            deleteProcessesQuietly(copy.getId());
            throw e;
        }

        // Step narration lives beside the recipe, keyed by recipe and step id; its listener copies it
        // onto the new ids so the copy plays without regenerating (and paying for) the audio.
        eventPublisher.publishEvent(new RecipeCopiedEvent(original.getId(), saved.getId(), userId,
                processCopy.processIdMap(), processCopy.nodeIdMaps()));
        eventPublisher.publishEvent(new RecipeNutritionInputsChangedEvent(saved.getId()));

        log.info("event=recipe_copied sourceRecipeId={} recipeId={} userId={} processCount={} ingredientCount={}",
                original.getId(), saved.getId(), userId, sizeOf(processCopy.processIdMap()), sizeOf(saved.getIngredients()));
        return mapper.toDTO(saved);
    }

    /**
     * {@inheritDoc}
     */
    public RecipeDetailResponseDTO getRecipeDetails(Long recipeId, Long requestingUserId) {
        RecipeTemplate recipe = requireAccessible(recipeId, requestingUserId);
        return mapper.toDetailDTO(recipe);
    }

    /**
     * {@inheritDoc}
     */
    public RecipeDetailResponseDTO updateIngredients(Long recipeId, Long userId, List<RecipeIngredientDTO> ingredients) {
        RecipeTemplate recipe = repo.findById(recipeId)
                .orElseThrow(() -> new NoSuchElementException("Recipe not found: " + recipeId));
        requireOwner(recipe, userId);

        RecipeTemplate saved = change(recipeId, userId, field("ingredients", mapper.toIngredientEntities(ingredients)));
        log.info("event=recipe_ingredients_updated recipeId={} userId={} ingredientCount={}",
                saved.getId(), userId, sizeOf(saved.getIngredients()));
        return mapper.toDetailDTO(saved);
    }

    /**
     * {@inheritDoc}
     */
    public RecipeDetailResponseDTO updateNutrition(Long recipeId, Long userId, NutritionInfoDTO nutrition) {
        RecipeTemplate recipe = repo.findById(recipeId)
                .orElseThrow(() -> new NoSuchElementException("Recipe not found: " + recipeId));
        requireOwner(recipe, userId);

        RecipeTemplate saved = change(recipeId, userId, field("nutrition", mapper.toNutritionEntity(nutrition)));
        log.info("event=recipe_nutrition_updated recipeId={} userId={} cleared={}",
                saved.getId(), userId, saved.getNutrition() == null);
        // Servings may have changed, which changes the derived per-serving values: this answer shows them.
        eventPublisher.publishEvent(new RecipeNutritionInputsChangedEvent(saved.getId(), true));
        saved = repo.findById(saved.getId()).orElse(saved);
        return mapper.toDetailDTO(saved);
    }

    /**
     * {@inheritDoc}
     */
    public ProcessResponseDTO getMainProcess(Long recipeId, Long requestingUserId) {
        RecipeTemplate recipe = requireAccessible(recipeId, requestingUserId);
        if (recipe.getMainProcessId() == null) {
            throw new NoSuchElementException("Recipe " + recipeId + " does not have a main process yet");
        }
        return processService.get(recipeId, recipe.getMainProcessId(), requestingUserId);
    }

    /**
     * {@inheritDoc}
     */
    public ProcessResponseDTO createMainProcess(Long recipeId, Long userId) {
        synchronized (mainProcessLocks.computeIfAbsent(recipeId, id -> new Object())) {
            return createMainProcessOnce(recipeId, userId);
        }
    }

    /** The body of {@link #createMainProcess}; its race handling still covers calls from other instances. */
    private ProcessResponseDTO createMainProcessOnce(Long recipeId, Long userId) {
        RecipeTemplate recipe = repo.findById(recipeId)
                .orElseThrow(() -> new NoSuchElementException("Recipe not found: " + recipeId));
        requireOwner(recipe, userId);

        if (recipe.getMainProcessId() != null) {
            // Idempotent: a main process already exists, so repeated calls never create a second one.
            return processService.get(recipeId, recipe.getMainProcessId(), userId);
        }

        // A MAIN process can exist without being linked yet (an earlier call that was interrupted,
        // or a concurrent one still in flight) — adopt it rather than creating a second one.
        Optional<ProcessResponseDTO> unlinkedMain = findMainProcess(recipeId, userId);
        if (unlinkedMain.isPresent()) {
            return processService.get(recipeId, linkMainProcess(recipeId, unlinkedMain.get().getId()), userId);
        }

        ProcessRequestDTO dto = new ProcessRequestDTO();
        dto.setType(ProcessType.MAIN);
        dto.setName(recipe.getName());
        dto.setDescription(recipe.getDescription());

        ProcessResponseDTO created;
        try {
            created = processService.create(recipeId, userId, dto);
        } catch (ProcessValidationException e) {
            // Lost a race: a concurrent call created the MAIN process between the check above and
            // this insert, so the validator rejected a second one. Use that one instead.
            Optional<ProcessResponseDTO> concurrentMain = findMainProcess(recipeId, userId);
            if (concurrentMain.isEmpty()) {
                throw e;
            }
            return processService.get(recipeId, linkMainProcess(recipeId, concurrentMain.get().getId()), userId);
        }

        Long linkedId = linkMainProcess(recipeId, created.getId());
        if (!created.getId().equals(linkedId)) {
            // Both concurrent calls inserted a MAIN process; the other one was linked first, so
            // this one is an unreferenced duplicate.
            processService.delete(recipeId, created.getId(), userId);
            return processService.get(recipeId, linkedId, userId);
        }
        return created;
    }

    private Optional<ProcessResponseDTO> findMainProcess(Long recipeId, Long userId) {
        return processService.listByRecipe(recipeId, userId)
                .stream()
                .filter(process -> process.getType() == ProcessType.MAIN)
                .findFirst();
    }

    /**
     * Links {@code processId} as the recipe's main process unless it already has one, and returns
     * whichever process id the recipe actually ends up linked to.
     */
    private Long linkMainProcess(Long recipeId, Long processId) {
        repo.linkMainProcessIfUnset(recipeId, processId);
        return repo.findById(recipeId)
                .map(RecipeTemplate::getMainProcessId)
                .orElseThrow(() -> new NoSuchElementException("Recipe not found: " + recipeId));
    }

    /**
     * Verifies that a recipe is accessible for reading by the given user: the owner can always
     * read it; a non-owner (or unauthenticated caller) can read it only if it is
     * {@link Visibility#PUBLIC}.
     *
     * @param recipeId         the id of the recipe to fetch
     * @param requestingUserId the id of the requesting user, or null if unauthenticated
     * @return the recipe, if accessible
     * @throws NoSuchElementException      if no recipe exists with the given id
     * @throws RecipeAccessDeniedException if the recipe is private and requestingUserId is not its owner
     */
    private RecipeTemplate requireAccessible(Long recipeId, Long requestingUserId) {
        RecipeTemplate recipe = repo.findById(recipeId)
                .orElseThrow(() -> new NoSuchElementException("Recipe not found: " + recipeId));
        if (recipe.isReadableBy(requestingUserId)) {
            return recipe;
        }
        throw new RecipeAccessDeniedException("You do not have permission to view this recipe");
    }

    /** Makes a newly created recipe the first and main version of its own version group. */
    private static void startVersionGroup(RecipeTemplate recipe) {
        recipe.setVersionGroupId(recipe.getId());
        recipe.setVersionNumber(1);
        recipe.setPrimaryVersion(true);
    }

    /**
     * Verifies that userId is the owner of the given recipe template.
     *
     * @param pt     the template to check ownership of
     * @param userId the id of the user attempting the operation
     * @throws RecipeAccessDeniedException if userId is null or does not match the template owner
     */
    private void requireOwner(RecipeTemplate pt, Long userId){
        if (userId == null || !userId.equals(pt.getCreatedBy())) {
            throw new RecipeAccessDeniedException("You do not have permission to modify this recipe");
        }
    }

    private static int sizeOf(java.util.Collection<?> items) {
        return items == null ? 0 : items.size();
    }

    private static int sizeOf(java.util.Map<?, ?> items) {
        return items == null ? 0 : items.size();
    }

    private List<RecipeIngredient> cloneIngredients(List<RecipeIngredient> ingredients) {
        return RecipeContentCopies.cloneIngredients(ingredients);
    }

    private NutritionInfo cloneNutrition(NutritionInfo nutrition) {
        return RecipeContentCopies.cloneNutrition(nutrition);
    }
}
