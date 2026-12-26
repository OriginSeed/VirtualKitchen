package com.processVisualisation.virtualKitchen.recipe.model;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.annotation.ReadOnlyProperty;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * MongoDB document representing a reusable recipe definition ("process template"),
 * with a {@link Visibility} controlling who can see it. {@code SEQUENCE_NAME}
 * names the counter used to generate its id.
 *
 * <p>This is the aggregate root of the Recipe -&gt; Process -&gt;
 * ProcessNode model: {@link #ingredients} and {@link #nutrition} are the
 * recipe's own data, and {@link #mainProcessId} points at this recipe's
 * top-level {@link Process} (type {@code MAIN}), whose nodes/edges hold the
 * actual step/condition/subprocess graph. All three are additive and
 * nullable/empty by default so existing documents remain valid without a
 * migration purely for that reason (Spring Data leaves a field's default
 * value untouched for any key absent from the stored document).</p>
 */
@Data
@Document(collection = "process_template")
public class RecipeTemplate {

    public static final String SEQUENCE_NAME = "process_template_sequence";

    @Id
    private Long id;

    private String name;
    private String description;

    @Indexed
    private Long createdBy;

    @Indexed
    private Visibility visibility = Visibility.PRIVATE;

    private List<RecipeIngredient> ingredients = new ArrayList<>();

    /** Author-entered nutrition; a non-null field here overrides the same field of {@link #derivedNutrition}. */
    private NutritionInfo nutrition;

    /**
     * Nutrition calculated from the process steps' ingredient lines. Written only by
     * {@code RecipeNutritionService} (a targeted update, never a whole-document save), so it is read-only
     * for whole-document saves, which must never write back a stale copy.
     */
    @ReadOnlyProperty
    private DerivedNutrition derivedNutrition;

    /**
     * The recipe's own default preparation guidance (routine washing, peeling, patting dry...) shown in the
     * editor's Preparation section, so generated and written steps needn't repeat it. Null means the
     * application's default text.
     */
    private String preparationNotes;

    /**
     * The owner's own tips for people cooking this recipe ("Chef's notes"), shown to every reader on the
     * recipe's process view. Null when the owner has written none. Not carried into other users' copies.
     */
    private String ownerNotes;

    /** The id of this recipe's top-level (type MAIN) {@link Process}. Null until migrated/created. */
    private Long mainProcessId;

    /**
     * The public recipe this one was copied from via "Add to My Recipes", so the app can tell a reader they
     * already have it. Null for recipes created from scratch (and for copies made before this was recorded).
     */
    private Long copiedFromRecipeId;

    /**
     * Groups the versions of one recipe: every version is its own document (own id, processes, storyboard...)
     * and they share this id, which is the id of the group's first version. Null on documents written before
     * versioning, which count as a group of one (see {@link #groupId()}).
     */
    @Indexed
    private Long versionGroupId;

    /** 1, 2, 3... within the group, never reused. Null (pre-versioning documents) means 1. */
    private Integer versionNumber;

    /** Optional name the owner gives a version, such as "Less spicy". */
    private String versionLabel;

    /**
     * The group's main version: the one recipe lists, Discover, share links and other users see. Exactly one
     * per group. Null (pre-versioning documents) means true.
     */
    private Boolean primaryVersion;

    /** The version this one was copied from; null when it was started empty (or is a group's first version). */
    private Long createdFromVersionId;

    /**
     * Optimistic-concurrency counter for the recipe-level process save ({@code PUT .../processes}):
     * bumped atomically by {@code RecipeTemplateRepository.claimProcessRevision} on every batch save,
     * so a client saving from a stale base is rejected instead of silently overwriting a newer save.
     * Null (absent on older documents) means 0. Read-only for whole-document saves (ingredients,
     * nutrition, copy...), which must never write back a stale value read before a concurrent claim.
     */
    @ReadOnlyProperty
    private Long processRevision;

    /**
     * The id the client gave its last successful steps save. When the answer to a save is lost, the client's next save
     * still names the old revision; recognising its own last save here keeps that from being a conflict with itself.
     */
    @ReadOnlyProperty
    private String lastSaveId;

    /** The id the client gave the request that created this recipe, so sending it twice creates one recipe. */
    private String clientRequestId;

    @CreatedDate
    private LocalDateTime createdAt;

    @LastModifiedDate
    private LocalDateTime updatedAt;

    /** The id shared by every version of this recipe; a pre-versioning document is its own group. */
    public Long groupId() {
        return versionGroupId != null ? versionGroupId : id;
    }

    /** This version's number, 1 for pre-versioning documents. */
    public int effectiveVersionNumber() {
        return versionNumber != null ? versionNumber : 1;
    }

    /** Whether this is its group's main version (pre-versioning documents are). */
    public boolean isPrimary() {
        return !Boolean.FALSE.equals(primaryVersion);
    }

    /** Whether {@code userId} owns this recipe. */
    public boolean isOwnedBy(Long userId) {
        return userId != null && userId.equals(createdBy);
    }

    /**
     * Read access: the owner can read every version; anyone else only the main version of a public recipe, so
     * an owner's other versions stay private drafts.
     */
    public boolean isReadableBy(Long userId) {
        return isOwnedBy(userId) || (visibility == Visibility.PUBLIC && isPrimary());
    }
}
