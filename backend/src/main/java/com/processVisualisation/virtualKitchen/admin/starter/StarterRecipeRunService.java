package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.DishChoice;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.FindDishesRequest;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.Settings;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.StartRunRequest;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Dish;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.DishStatus;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Status;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.NarrationProperties;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import com.processVisualisation.virtualKitchen.recipe.service.RecipeTemplateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/** What an admin does with starter runs. The work itself is {@link StarterRecipeRunner}'s. */
@Service
public class StarterRecipeRunService {

    static final String ANOTHER_RUN = "Another run is still going on. Wait until it is done, or stop it.";

    private static final Logger log = LoggerFactory.getLogger(StarterRecipeRunService.class);

    private final StarterRecipeRunStore store;
    private final DishSuggestionService suggestions;
    private final PublicRecipeNames publicNames;
    private final StarterRecipeCredits credits;
    private final StarterRecipeProperties properties;
    private final NarrationProperties narration;
    private final RecipeTemplateService recipes;

    public StarterRecipeRunService(StarterRecipeRunStore store, DishSuggestionService suggestions, PublicRecipeNames publicNames,
                                   StarterRecipeCredits credits, StarterRecipeProperties properties,
                                   NarrationProperties narration, RecipeTemplateService recipes) {
        this.store = store;
        this.suggestions = suggestions;
        this.publicNames = publicNames;
        this.credits = credits;
        this.properties = properties;
        this.narration = narration;
        this.recipes = recipes;
    }

    // --- before a run --------------------------------------------------------------------------

    public Settings settings(Long adminId) {
        StarterRecipeCredits.Prices prices = credits.prices(adminId);
        return new Settings(setupProblem(), properties.getMaxPerRun(), prices.perRecipe(), prices.perSearch(), prices.available());
    }

    public List<DishSuggestionService.Dish> findDishes(Long adminId, FindDishesRequest request) {
        requireReady();
        List<String> regions = distinct(request.regions());
        int total = Math.max(1, regions.size()) * request.perRegion();
        if (total > properties.getMaxPerRun()) {
            throw StarterRecipeException.badRequest("One run makes at most " + properties.getMaxPerRun() + " recipes. You asked for " + total + ".");
        }
        return suggestions.find(adminId, request.country().strip(), regions, request.perRegion(), clean(request.wishes()), request.requestId());
    }

    /** Why recipes made here would not work for others, or null. */
    private String setupProblem() {
        if (!properties.isEnabled()) return "Starter recipes are switched off on this server.";
        NarrationProperties.Storage storage = narration.getStorage();
        if (!"supabase".equalsIgnoreCase(storage.getType()) && isThisMachine(storage.getFilesystem().getPublicBaseUrl())) {
            return "The voice is saved on this computer only, so nobody else could hear it. Set NARRATION_STORAGE=supabase on "
                    + "the server and restart it.";
        }
        return null;
    }

    private static boolean isThisMachine(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null || host.equals("localhost") || host.endsWith(".localhost") || host.startsWith("127.") || host.equals("[::1]");
        } catch (IllegalArgumentException | NullPointerException e) {
            return true;
        }
    }

    private void requireReady() {
        String problem = setupProblem();
        if (problem != null) throw StarterRecipeException.conflict(problem);
    }

    // --- a run ---------------------------------------------------------------------------------

    /** Starts a run with the chosen dishes. The same request id again returns the run it started. */
    public StarterRecipeRun start(Long adminId, StartRunRequest request) {
        StarterRecipeRun existing = store.find(request.requestId()).orElse(null);
        if (existing != null) return existing;
        requireReady();

        Map<String, DishChoice> dishes = new LinkedHashMap<>();
        request.dishes().forEach(dish -> dishes.putIfAbsent(PublicRecipeNames.key(dish.name()), dish));
        if (dishes.size() > properties.getMaxPerRun()) {
            throw StarterRecipeException.badRequest("One run makes at most " + properties.getMaxPerRun() + " recipes.");
        }
        Set<String> taken = publicNames.all().stream().map(PublicRecipeNames::key).collect(Collectors.toSet());
        dishes.forEach((key, dish) -> {
            if (taken.contains(key)) throw StarterRecipeException.badRequest("\"" + dish.name() + "\" is already public. Leave it out.");
        });
        StarterRecipeCredits.Prices prices = credits.prices(adminId);
        if (prices.affordableRecipes() < 1) {
            throw StarterRecipeException.conflict("One recipe needs up to " + prices.perRecipe() + " credits. You have " + prices.available() + ".");
        }

        Instant now = Instant.now();
        StarterRecipeRun run = new StarterRecipeRun();
        run.setId(request.requestId());
        run.setStartedBy(adminId);
        run.setCountry(request.country().strip());
        run.setRegions(distinct(request.regions()));
        run.setWishes(clean(request.wishes()));
        run.setStatus(Status.RUNNING);
        run.setActiveKey(StarterRecipeRun.ACTIVE);
        run.setCreatedAt(now);
        run.setUpdatedAt(now);
        run.setDishes(dishes.values().stream().map(choice -> {
            Dish dish = new Dish(UUID.randomUUID().toString(), choice.name().strip(), clean(choice.region()), clean(choice.description()));
            dish.moveTo(DishStatus.WAITING, now);
            return dish;
        }).toList());
        try {
            store.insert(run);
        } catch (DuplicateKeyException e) {
            return store.find(request.requestId()).orElseThrow(() -> StarterRecipeException.conflict(ANOTHER_RUN));
        }
        log.info("event=starter_run_started runId={} dishes={} regions={}", run.getId(), run.getDishes().size(), run.getRegions().size());
        return run;
    }

    public List<StarterRecipeRun> latest() {
        return store.latest();
    }

    /** @throws NoSuchElementException when there is no such run */
    public StarterRecipeRun get(String runId) {
        return store.find(runId).orElseThrow(() -> new NoSuchElementException("Run not found: " + runId));
    }

    /** No further recipe starts; those in progress are finished. */
    public StarterRecipeRun stop(String runId) {
        StarterRecipeRun run = get(runId);
        if (run.getActiveKey() != null && store.changeStatus(runId, List.of(Status.RUNNING, Status.PAUSED), Status.STOPPED, null)) {
            log.info("event=starter_run_stopped runId={}", runId);
        }
        return get(runId);
    }

    /** Goes on with the dishes a paused or stopped run did not start. */
    public StarterRecipeRun resume(String runId) {
        requireReady();
        if (get(runId).count(DishStatus.WAITING) == 0) throw StarterRecipeException.conflict("Every dish of this run was started already.");
        reactivate(() -> store.changeStatus(runId, List.of(Status.PAUSED, Status.STOPPED), Status.RUNNING, null));
        return get(runId);
    }

    /** Has what didn't work made again: one dish, or every dish that can be ({@code dishId} null). */
    public StarterRecipeRun retry(String runId, String dishId) {
        requireReady();
        StarterRecipeRun run = get(runId);
        List<Dish> again = run.getDishes().stream()
                .filter(dish -> dish.isRetryable() && (dishId == null || dishId.equals(dish.getDishId())))
                .toList();
        if (again.isEmpty()) throw StarterRecipeException.conflict("There is nothing to try again.");
        StarterRecipeCredits.Prices prices = credits.prices(run.getStartedBy());
        if (prices.affordableRecipes() < again.size()) {
            throw StarterRecipeException.conflict("This needs up to " + prices.perRecipe() * again.size() + " credits. The account has "
                    + prices.available() + ".");
        }

        boolean active = run.getActiveKey() != null;
        for (Dish dish : again) {
            dish.startOver();
            dish.setStartedOn(StarterRecipeRunner.SERVER_ID);
            dish.moveTo(dish.getWorkflowId() == null ? DishStatus.WRITING : DishStatus.STEPS, Instant.now());
            if (active) store.saveDish(runId, dish);
        }
        // A stopped run stays stopped: only these dishes are made.
        Status next = run.getStatus() == Status.FINISHED ? Status.RUNNING : run.getStatus();
        // An active run may have been closed since it was read, so it is marked as going on either way.
        reactivate(() -> active ? store.changeStatus(runId, List.of(Status.values()), next, run.getPauseReason()) : store.reopen(run, next));
        log.info("event=starter_run_retry runId={} dishes={}", runId, again.size());
        return get(runId);
    }

    /** Takes back what the run published. */
    public StarterRecipeRun makePrivate(String runId) {
        StarterRecipeRun run = get(runId);
        if (run.getActiveKey() != null) throw StarterRecipeException.conflict("The run is still going on. Stop it first.");
        int count = 0;
        for (Dish dish : run.getDishes()) {
            if (dish.getStatus() != DishStatus.PUBLISHED) continue;
            try {
                recipes.updateVisibility(dish.getRecipeId(), run.getStartedBy(), Visibility.PRIVATE);
            } catch (NoSuchElementException e) {
                log.info("event=starter_recipe_already_deleted runId={} recipeId={}", runId, dish.getRecipeId());
            }
            dish.moveTo(DishStatus.MADE_PRIVATE, Instant.now());
            store.saveDish(runId, dish);
            count++;
        }
        log.info("event=starter_run_made_private runId={} recipes={}", runId, count);
        return get(runId);
    }

    private static void reactivate(BooleanSupplier change) {
        try {
            if (!change.getAsBoolean()) throw StarterRecipeException.conflict("The run changed in the meantime. Look again.");
        } catch (DuplicateKeyException e) {
            throw StarterRecipeException.conflict(ANOTHER_RUN);
        }
    }

    /** Each region once, whatever its spelling. */
    private static List<String> distinct(List<String> regions) {
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (regions != null) {
            regions.forEach(region -> {
                if (seen.add(PublicRecipeNames.key(region))) out.add(region.strip());
            });
        }
        return out;
    }

    private static String clean(String text) {
        return StringUtils.hasText(text) ? text.strip() : null;
    }
}
