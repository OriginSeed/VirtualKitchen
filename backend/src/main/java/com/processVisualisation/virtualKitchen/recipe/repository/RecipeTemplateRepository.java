package com.processVisualisation.virtualKitchen.recipe.repository;

import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.data.mongodb.repository.Update;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data MongoDB repository for {@link RecipeTemplate} documents, which represent the
 * reusable, user-authored recipe/process templates (name, description, owner, visibility) that
 * template steps, executions, and copies are built from.
 */
public interface RecipeTemplateRepository extends MongoRepository<RecipeTemplate, Long>, RecipeTemplateUpdates {

    /**
     * Fetches all recipe templates owned by a given user.
     *
     * @param createdBy the id of the owning user to filter by
     * @return the templates created by that user
     */
    List<RecipeTemplate> findByCreatedBy(Long createdBy);

    /**
     * Fetches all recipe templates with the given visibility that were NOT created by the given
     * user, used to list globally shared/public recipes available to a user.
     *
     * @param visibility the visibility to filter by (e.g. {@code PUBLIC})
     * @param createdBy  the id of the user to exclude as owner
     * @return the matching templates owned by other users
     */
    List<RecipeTemplate> findByVisibilityAndCreatedByNot(Visibility visibility, Long createdBy);

    /**
     * {@link #findByCreatedBy}, main versions only: a recipe list shows each recipe once, not every version.
     * Pre-versioning documents (no {@code primaryVersion}) count as main.
     */
    @Query("{ 'createdBy': ?0, 'primaryVersion': { '$ne': false } }")
    List<RecipeTemplate> findPrimaryByCreatedBy(Long createdBy);

    /** {@link #findByVisibilityAndCreatedByNot}, main versions only. */
    @Query("{ 'visibility': ?0, 'createdBy': { '$ne': ?1 }, 'primaryVersion': { '$ne': false } }")
    List<RecipeTemplate> findPrimaryByVisibilityAndCreatedByNot(Visibility visibility, Long createdBy);

    /**
     * Every version of a recipe: the documents carrying {@code groupId}, plus the group's first version when it
     * was written before versioning (so it has no {@code versionGroupId} yet and its own id is the group id).
     */
    @Query("{ '$or': [ { 'versionGroupId': ?0 }, { '_id': ?0, 'versionGroupId': null } ] }")
    List<RecipeTemplate> findGroup(Long groupId);

    /** Every version of every given group, in one query (to count each listed recipe's versions). */
    @Query(value = "{ '$or': [ { 'versionGroupId': { '$in': ?0 } }, { '_id': { '$in': ?0 }, 'versionGroupId': null } ] }",
            fields = "{ '_id': 1, 'versionGroupId': 1 }")
    List<RecipeTemplate> findGroupIdsIn(Collection<Long> groupIds);

    /** Renames every version of a recipe at once: the name is shared by the whole group. */
    @Query("{ '$or': [ { 'versionGroupId': ?0 }, { '_id': ?0, 'versionGroupId': null } ] }")
    @Update("{ '$set': { 'name': ?1 } }")
    long setGroupName(Long groupId, String name);

    /** Sets every version's visibility at once: visibility is shared by the whole group. */
    @Query("{ '$or': [ { 'versionGroupId': ?0 }, { '_id': ?0, 'versionGroupId': null } ] }")
    @Update("{ '$set': { 'visibility': ?1 } }")
    long setGroupVisibility(Long groupId, Visibility visibility);

    /**
     * Marks every version of a group except {@code recipeId} as not main. Runs after {@link #markPrimary}: a recipe
     * with two main versions for a moment is harmless, one without any would vanish from every list.
     */
    @Query("{ '$or': [ { 'versionGroupId': ?0 }, { '_id': ?0 } ], '_id': { '$ne': ?1 } }")
    @Update("{ '$set': { 'primaryVersion': false } }")
    long clearOtherPrimaries(Long groupId, Long recipeId);

    /** Marks one version as its group's main version. */
    @Query("{ '_id': ?0 }")
    @Update("{ '$set': { 'primaryVersion': true } }")
    long markPrimary(Long recipeId);

    /**
     * Atomically sets a recipe's {@code mainProcessId}, but only if it has none yet, so two
     * concurrent "ensure a MAIN process" requests can never both link their own MAIN.
     *
     * @return the number of recipes updated: 1 if this call linked the process, 0 if the recipe
     *         already had a main process (or doesn't exist)
     */
    @Query("{ '_id': ?0, 'mainProcessId': null }")
    @Update("{ '$set': { 'mainProcessId': ?1 } }")
    long linkMainProcessIfUnset(Long recipeId, Long processId);

    /**
     * Atomically claims the next process revision of a recipe, but only if its current
     * {@code processRevision} still equals {@code expectedRevision} (optimistic concurrency for the
     * recipe-level process save). Use {@link #claimInitialProcessRevision} when the expected
     * revision is 0, since older documents have no {@code processRevision} field at all.
     *
     * @param saveId the client's id of this save, null when it sent none
     * @return 1 if the revision was claimed, 0 if the recipe was saved by someone else since
     *         {@code expectedRevision} (or doesn't exist)
     */
    @Query("{ '_id': ?0, 'processRevision': ?1 }")
    @Update("{ '$inc': { 'processRevision': 1 }, '$set': { 'lastSaveId': ?2 } }")
    long claimProcessRevision(Long recipeId, Long expectedRevision, String saveId);

    /**
     * {@link #claimProcessRevision} for an expected revision of 0: matches a recipe whose
     * {@code processRevision} is 0, null or absent (documents written before revisions existed).
     */
    @Query("{ '_id': ?0, '$or': [ { 'processRevision': 0 }, { 'processRevision': null } ] }")
    @Update("{ '$inc': { 'processRevision': 1 }, '$set': { 'lastSaveId': ?1 } }")
    long claimInitialProcessRevision(Long recipeId, String saveId);

    /**
     * Moves the revision on once more after the steps of a claimed save are written, and notes the time. Someone who
     * opened the recipe between the claim and the writing holds the claimed revision with the old steps; their next
     * save must be a conflict instead of putting the old steps back.
     *
     * @return 1, or 0 if the revision is no longer {@code claimedRevision}
     */
    @Query("{ '_id': ?0, 'processRevision': ?1 }")
    @Update("{ '$inc': { 'processRevision': 1 }, '$set': { 'updatedAt': ?2 } }")
    long finishProcessRevision(Long recipeId, Long claimedRevision, LocalDateTime updatedAt);

    /** The latest copy {@code userId} made of {@code sourceRecipeId}. */
    Optional<RecipeTemplate> findFirstByCreatedByAndCopiedFromRecipeIdOrderByCreatedAtDesc(Long userId, Long sourceRecipeId);

    /** The recipe {@code userId}'s request {@code clientRequestId} created, if it already did. */
    Optional<RecipeTemplate> findFirstByCreatedByAndClientRequestId(Long userId, String clientRequestId);

    /**
     * Unconditionally bumps a recipe's process revision — for a batch save sent without a base
     * revision (older clients), so clients that do send one still notice the change.
     */
    @Query("{ '_id': ?0 }")
    @Update("{ '$inc': { 'processRevision': 1 } }")
    long incrementProcessRevision(Long recipeId);

    /**
     * Best-effort undo of a claim whose save then failed, so the client's retry from the same base
     * revision isn't rejected as a conflict with itself. Only applies while nobody else has claimed
     * a newer revision in the meantime.
     */
    @Query("{ '_id': ?0, 'processRevision': ?1 }")
    @Update("{ '$inc': { 'processRevision': -1 } }")
    long releaseProcessRevision(Long recipeId, Long claimedRevision);

    /**
     * Marks a recipe as changed now — when one of its processes (its steps) is saved, which is not a save of the
     * recipe document itself — so "recently updated" reflects editing the recipe's steps. Leaves {@code createdAt}
     * alone.
     */
    @Query("{ '_id': ?0 }")
    @Update("{ '$set': { 'updatedAt': ?1 } }")
    long touchUpdatedAt(Long recipeId, LocalDateTime updatedAt);
}
