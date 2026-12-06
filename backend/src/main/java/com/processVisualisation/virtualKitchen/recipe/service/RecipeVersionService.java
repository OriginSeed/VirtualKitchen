package com.processVisualisation.virtualKitchen.recipe.service;

import com.processVisualisation.virtualKitchen.common.persistence.SequenceGeneratorService;
import com.processVisualisation.virtualKitchen.recipe.dto.CreateRecipeVersionRequestDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeDetailResponseDTO;
import com.processVisualisation.virtualKitchen.recipe.dto.RecipeVersionSummaryDTO;
import com.processVisualisation.virtualKitchen.recipe.event.RecipeCopiedEvent;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
import com.processVisualisation.virtualKitchen.recipe.mapper.RecipeTemplateMapper;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.nutrition.RecipeNutritionInputsChangedEvent;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Recipe versions. Every version is its own {@link RecipeTemplate} document — with its own id, processes,
 * storyboard, narration and nutrition, all of which are already keyed by recipe id — and the versions of one
 * recipe share a {@link RecipeTemplate#getVersionGroupId() versionGroupId}. Exactly one version per group is
 * the main ({@code primaryVersion}) one: the one recipe lists, Discover, share links and other users see. The
 * name and visibility are shared by the whole group; everything else belongs to each version.
 */
@Service
public class RecipeVersionService {

    private static final Logger log = LoggerFactory.getLogger(RecipeVersionService.class);

    private static final Comparator<RecipeTemplate> BY_VERSION =
            Comparator.comparingInt(RecipeTemplate::effectiveVersionNumber).thenComparing(RecipeTemplate::getId);

    private final RecipeTemplateRepository repo;
    private final RecipeTemplateMapper mapper;
    private final SequenceGeneratorService seq;
    private final ProcessService processService;
    private final RecipeTemplateService recipeTemplateService;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * One lock per version group, so two versions created at once can't take the same number and the main
     * version changes one at a time.
     */
    private final ConcurrentHashMap<Long, Object> groupLocks = new ConcurrentHashMap<>();

    public RecipeVersionService(
            RecipeTemplateRepository repo,
            RecipeTemplateMapper mapper,
            SequenceGeneratorService seq,
            ProcessService processService,
            RecipeTemplateService recipeTemplateService,
            ApplicationEventPublisher eventPublisher
    ) {
        this.repo = repo;
        this.mapper = mapper;
        this.seq = seq;
        this.processService = processService;
        this.recipeTemplateService = recipeTemplateService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Lists a recipe's versions, oldest first. The owner sees every version; anyone else only the main version.
     *
     * @param recipeId         the id of any version of the recipe
     * @param requestingUserId the caller, or null if unauthenticated
     */
    public List<RecipeVersionSummaryDTO> list(Long recipeId, Long requestingUserId) {
        RecipeTemplate recipe = find(recipeId);
        if (!recipe.isReadableBy(requestingUserId)) {
            throw new RecipeAccessDeniedException("You do not have permission to view this recipe");
        }
        if (!recipe.isOwnedBy(requestingUserId)) {
            return List.of(toSummary(recipe));
        }
        return versionsOf(recipe).stream().map(RecipeVersionService::toSummary).toList();
    }

    /**
     * Adds a version to a recipe, as a copy of its newest version, a copy of {@code recipeId}, or an empty flow
     * (keeping {@code recipeId}'s description and ingredients). The new version is not the main one.
     *
     * @param recipeId the version the request is made on
     * @param userId   the caller, who must own the recipe
     * @return the new version
     */
    public RecipeDetailResponseDTO create(Long recipeId, Long userId, CreateRecipeVersionRequestDTO request) {
        RecipeTemplate current = requireOwned(recipeId, userId);
        CreateRecipeVersionRequestDTO.Source source = request.getSource() != null
                ? request.getSource()
                : CreateRecipeVersionRequestDTO.Source.LATEST;

        RecipeTemplate saved;
        RecipeTemplate copiedFrom;
        synchronized (lockFor(current.groupId())) {
            List<RecipeTemplate> versions = versionsOf(current);
            stampFirstVersion(versions);
            RecipeTemplate newest = versions.get(versions.size() - 1);
            copiedFrom = switch (source) {
                case LATEST -> newest;
                case THIS_VERSION -> current;
                case EMPTY -> null;
            };
            RecipeTemplate basis = copiedFrom != null ? copiedFrom : current;

            RecipeTemplate version = new RecipeTemplate();
            version.setId(seq.generateSequence(RecipeTemplate.SEQUENCE_NAME));
            version.setVersionGroupId(current.groupId());
            version.setVersionNumber(newest.effectiveVersionNumber() + 1);
            version.setVersionLabel(cleanLabel(request.getLabel()));
            version.setPrimaryVersion(false);
            version.setCreatedFromVersionId(copiedFrom != null ? copiedFrom.getId() : null);
            // Shared by the whole group.
            version.setName(current.getName());
            version.setVisibility(current.getVisibility());
            version.setCreatedBy(current.getCreatedBy());
            version.setCopiedFromRecipeId(current.getCopiedFromRecipeId());
            // This version's own content.
            version.setDescription(basis.getDescription());
            version.setIngredients(RecipeContentCopies.cloneIngredients(basis.getIngredients()));
            if (copiedFrom != null) {
                version.setNutrition(RecipeContentCopies.cloneNutrition(copiedFrom.getNutrition()));
                version.setPreparationNotes(copiedFrom.getPreparationNotes());
                version.setOwnerNotes(copiedFrom.getOwnerNotes());
            }
            // Saved before its processes: ProcessValidator requires each process's recipe to exist.
            saved = repo.save(version);
        }

        try {
            if (copiedFrom != null) {
                copyProcesses(copiedFrom, saved, userId);
            } else {
                recipeTemplateService.createMainProcess(saved.getId(), userId);
            }
        } catch (RuntimeException e) {
            // Process copies are validated before any is saved, so only the new document needs removing.
            processService.deleteAllForRecipe(saved.getId());
            repo.deleteById(saved.getId());
            throw e;
        }
        eventPublisher.publishEvent(new RecipeNutritionInputsChangedEvent(saved.getId()));

        log.info("event=recipe_version_created recipeId={} groupId={} versionNumber={} source={} sourceRecipeId={} userId={}",
                saved.getId(), saved.getVersionGroupId(), saved.getVersionNumber(), source,
                copiedFrom != null ? copiedFrom.getId() : null, userId);
        return mapper.toDetailDTO(repo.findById(saved.getId()).orElse(saved));
    }

    /**
     * Makes {@code recipeId} its recipe's main version.
     *
     * @return the recipe's versions afterwards
     */
    public List<RecipeVersionSummaryDTO> setPrimary(Long recipeId, Long userId) {
        RecipeTemplate recipe = requireOwned(recipeId, userId);
        synchronized (lockFor(recipe.groupId())) {
            List<RecipeTemplate> versions = versionsOf(recipe);
            stampFirstVersion(versions);
            repo.clearPrimary(recipe.groupId());
            repo.markPrimary(recipeId);
        }
        log.info("event=recipe_version_primary_set recipeId={} groupId={} userId={}", recipeId, recipe.groupId(), userId);
        return list(recipeId, userId);
    }

    /**
     * Renames a version; a blank label removes its name.
     *
     * @return the version afterwards
     */
    public RecipeDetailResponseDTO rename(Long recipeId, Long userId, String label) {
        RecipeTemplate recipe = requireOwned(recipeId, userId);
        recipe.setVersionLabel(cleanLabel(label));
        RecipeTemplate saved = repo.save(recipe);
        log.info("event=recipe_version_renamed recipeId={} userId={} cleared={}", recipeId, userId, saved.getVersionLabel() == null);
        return mapper.toDetailDTO(saved);
    }

    /**
     * Deletes one version and its processes. The last version can't be deleted this way (delete the recipe
     * instead). Deleting the main version makes the newest remaining version the main one.
     *
     * @return the recipe's remaining versions
     */
    public List<RecipeVersionSummaryDTO> delete(Long recipeId, Long userId) {
        RecipeTemplate recipe = requireOwned(recipeId, userId);
        RecipeTemplate promoted = null;
        List<RecipeTemplate> remaining;
        synchronized (lockFor(recipe.groupId())) {
            List<RecipeTemplate> versions = versionsOf(recipe);
            if (versions.size() <= 1) {
                throw new IllegalArgumentException("A recipe's only version can't be deleted; delete the recipe instead");
            }
            stampFirstVersion(versions);
            processService.deleteAllForRecipe(recipeId);
            repo.deleteById(recipeId);
            remaining = new ArrayList<>(versions);
            remaining.removeIf(version -> version.getId().equals(recipeId));
            if (recipe.isPrimary()) {
                promoted = remaining.get(remaining.size() - 1);
                repo.markPrimary(promoted.getId());
                promoted.setPrimaryVersion(true);
            }
        }
        log.info("event=recipe_version_deleted recipeId={} groupId={} userId={} promotedRecipeId={}",
                recipeId, recipe.groupId(), userId, promoted != null ? promoted.getId() : null);
        return remaining.stream().map(RecipeVersionService::toSummary).toList();
    }

    /** Copies {@code source}'s processes onto the new version and points its mainProcessId at the copied MAIN. */
    private void copyProcesses(RecipeTemplate source, RecipeTemplate target, Long userId) {
        RecipeProcessCopyResult processCopy = processService.copyAllToRecipe(source.getId(), target.getId());
        if (processCopy.mainProcessId() != null) {
            repo.linkMainProcessIfUnset(target.getId(), processCopy.mainProcessId());
        }
        // Step narration is keyed by recipe and step id; its listener copies it onto the new ids.
        eventPublisher.publishEvent(new RecipeCopiedEvent(source.getId(), target.getId(), userId,
                processCopy.processIdMap(), processCopy.nodeIdMaps()));
    }

    /** The recipe's versions, oldest first. Always includes {@code recipe} itself. */
    private List<RecipeTemplate> versionsOf(RecipeTemplate recipe) {
        List<RecipeTemplate> versions = new ArrayList<>(repo.findGroup(recipe.groupId()));
        if (versions.stream().noneMatch(version -> version.getId().equals(recipe.getId()))) {
            versions.add(recipe);
        }
        versions.sort(BY_VERSION);
        return versions;
    }

    /**
     * A group's first version written before versioning has no version fields stored; writes them before a
     * second version joins it, so group queries and the main-version flag no longer rely on the fallbacks.
     */
    private void stampFirstVersion(List<RecipeTemplate> versions) {
        for (RecipeTemplate version : versions) {
            if (version.getVersionGroupId() == null) {
                version.setVersionGroupId(version.getId());
                version.setVersionNumber(version.effectiveVersionNumber());
                version.setPrimaryVersion(version.isPrimary());
                repo.save(version);
            }
        }
    }

    private Object lockFor(Long groupId) {
        return groupLocks.computeIfAbsent(groupId, id -> new Object());
    }

    private RecipeTemplate find(Long recipeId) {
        return repo.findById(recipeId).orElseThrow(() -> new NoSuchElementException("Recipe not found: " + recipeId));
    }

    private RecipeTemplate requireOwned(Long recipeId, Long userId) {
        RecipeTemplate recipe = find(recipeId);
        if (!recipe.isOwnedBy(userId)) {
            throw new RecipeAccessDeniedException("You do not have permission to modify this recipe");
        }
        return recipe;
    }

    private static String cleanLabel(String label) {
        return label == null || label.isBlank() ? null : label.strip();
    }

    private static RecipeVersionSummaryDTO toSummary(RecipeTemplate recipe) {
        return RecipeVersionSummaryDTO.builder()
                .id(recipe.getId())
                .versionNumber(recipe.effectiveVersionNumber())
                .versionLabel(recipe.getVersionLabel())
                .primaryVersion(recipe.isPrimary())
                .createdFromVersionId(recipe.getCreatedFromVersionId())
                .createdAt(recipe.getCreatedAt())
                .updatedAt(recipe.getUpdatedAt())
                .build();
    }
}
