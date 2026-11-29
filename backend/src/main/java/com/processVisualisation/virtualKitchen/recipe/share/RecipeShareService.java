package com.processVisualisation.virtualKitchen.recipe.share;

import com.processVisualisation.virtualKitchen.recipe.event.RecipeVisibilityChangedEvent;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
import com.processVisualisation.virtualKitchen.recipe.model.RecipeTemplate;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import com.processVisualisation.virtualKitchen.recipe.repository.RecipeTemplateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.NoSuchElementException;

/**
 * Creates and resolves public share links to recipes (see {@link RecipeShareLink}). Only public recipes can be
 * shared, and a link only opens while its recipe stays public: going private revokes the link.
 */
@Service
public class RecipeShareService {

    private static final Logger log = LoggerFactory.getLogger(RecipeShareService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 16;

    private final RecipeShareLinkRepository links;
    private final RecipeTemplateRepository recipes;
    private final MongoTemplate mongoTemplate;
    private final ShareUrls urls;

    public RecipeShareService(RecipeShareLinkRepository links, RecipeTemplateRepository recipes,
                              MongoTemplate mongoTemplate, ShareUrls urls) {
        this.links = links;
        this.recipes = recipes;
        this.mongoTemplate = mongoTemplate;
        this.urls = urls;
    }

    /**
     * The recipe's active share link, created on first use. Anyone who can read the recipe may share it (the owner,
     * or any signed-in user for a public recipe), but only once it is public.
     *
     * @throws NoSuchElementException      when the recipe doesn't exist
     * @throws RecipeAccessDeniedException when the caller can't read it
     * @throws RecipeNotPublicException    when it is private
     */
    public ShareLinkDTO getOrCreate(Long recipeId, Long userId) {
        RecipeTemplate recipe = recipes.findById(recipeId).orElseThrow();
        if (!recipe.isReadableBy(userId)) {
            throw new RecipeAccessDeniedException("You don't have access to this recipe.");
        }
        if (recipe.getVisibility() != Visibility.PUBLIC) {
            throw new RecipeNotPublicException();
        }
        Long groupId = recipe.groupId();
        RecipeShareLink link = links.findFirstByVersionGroupIdAndRevokedAtIsNull(groupId).orElseGet(() -> {
            RecipeShareLink created = new RecipeShareLink();
            created.setToken(newToken());
            created.setVersionGroupId(groupId);
            created.setCreatedBy(userId);
            created.setCreatedAt(LocalDateTime.now());
            RecipeShareLink saved = links.save(created);
            log.info("event=recipe_share_link_created recipeId={} groupId={} userId={}", recipeId, groupId, userId);
            return saved;
        });
        return toDto(link.getToken());
    }

    /**
     * The public recipe a share token opens: the main version of its group, while the link is active and the
     * recipe public. Unknown, revoked and no-longer-public all answer the same "not found", so a token reveals
     * nothing about a private recipe.
     *
     * @throws NoSuchElementException when the link doesn't open a public recipe
     */
    public RecipeTemplate resolve(String token) {
        if (token == null || token.isBlank() || token.length() > 64) {
            throw new NoSuchElementException("Share link not found");
        }
        RecipeShareLink link = links.findByToken(token)
                .filter(RecipeShareLink::isActive)
                .orElseThrow(() -> new NoSuchElementException("Share link not found"));
        return recipes.findGroup(link.getVersionGroupId()).stream()
                .filter(RecipeTemplate::isPrimary)
                .filter(recipe -> recipe.getVisibility() == Visibility.PUBLIC)
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Share link not found"));
    }

    public ShareLinkDTO toDto(String token) {
        return new ShareLinkDTO(token, urls.shareUrl(token), urls.appUrl(token));
    }

    /** A recipe that goes private loses its share links for good; sharing it once public again makes a new one. */
    @EventListener
    public void onVisibilityChanged(RecipeVisibilityChangedEvent event) {
        if (event.visibility() == Visibility.PUBLIC || event.versionGroupId() == null) {
            return;
        }
        long revoked = mongoTemplate.updateMulti(
                Query.query(Criteria.where("versionGroupId").is(event.versionGroupId()).and("revokedAt").isNull()),
                Update.update("revokedAt", LocalDateTime.now()),
                RecipeShareLink.class).getModifiedCount();
        if (revoked > 0) {
            log.info("event=recipe_share_links_revoked groupId={} count={}", event.versionGroupId(), revoked);
        }
    }

    static String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
