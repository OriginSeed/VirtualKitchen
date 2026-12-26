package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.DishStatus;
import com.processVisualisation.virtualKitchen.common.web.InputLimits;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** What the starter recipes page sends and gets. */
public final class StarterRecipeDtos {

    static final int MAX_REGIONS = 10;
    private static final int MAX_PLACE = 60;
    private static final int MAX_WISHES = 300;
    private static final String REQUEST_ID = "[A-Za-z0-9-]{8,64}";

    private StarterRecipeDtos() {
    }

    /**
     * @param regions   none: the dishes are the country's
     * @param perRegion dishes for each region, or for the country
     */
    public record FindDishesRequest(
            @NotNull @Pattern(regexp = REQUEST_ID, message = "The request id is not valid") String requestId,
            @NotBlank(message = "Choose a country") @Size(max = MAX_PLACE) String country,
            @Size(max = MAX_REGIONS, message = "Choose at most " + MAX_REGIONS + " regions") List<@NotBlank @Size(max = MAX_PLACE) String> regions,
            @Min(1) @Max(100) int perRegion,
            @Size(max = MAX_WISHES) String wishes) {
    }

    /** @param requestId sending the same one again starts nothing new */
    public record StartRunRequest(
            @NotNull @Pattern(regexp = REQUEST_ID, message = "The request id is not valid") String requestId,
            @NotBlank(message = "Choose a country") @Size(max = MAX_PLACE) String country,
            @Size(max = MAX_REGIONS) List<@NotBlank @Size(max = MAX_PLACE) String> regions,
            @Size(max = MAX_WISHES) String wishes,
            @NotEmpty(message = "Choose at least one dish") List<@NotNull @Valid DishChoice> dishes) {
    }

    public record DishChoice(
            @Size(max = MAX_PLACE) String region,
            @NotBlank @Size(max = InputLimits.NAME) String name,
            @Size(max = 300) String description) {
    }

    /** @param dishId the dish to try again; null for every one that can be */
    public record RetryRequest(@Size(max = 64) String dishId) {
    }

    /**
     * What the page shows before a run.
     *
     * @param problem why no run can be started here, or null
     */
    public record Settings(String problem, int maxPerRun, int creditsPerRecipe, int creditsPerSearch, int availableCredits) {
    }

    /**
     * @param active something is still being done
     * @param counts dishes by status
     * @param dishes null in the list of runs
     */
    public record Run(String id, String country, List<String> regions, String wishes, StarterRecipeRun.Status status,
                      String pauseReason, boolean active, int total, Map<DishStatus, Long> counts, List<DishState> dishes,
                      Instant createdAt, Instant finishedAt) {

        static Run of(StarterRecipeRun run, boolean withDishes) {
            Map<DishStatus, Long> counts = new EnumMap<>(DishStatus.class);
            run.getDishes().forEach(dish -> counts.merge(dish.getStatus(), 1L, Long::sum));
            return new Run(run.getId(), run.getCountry(), run.getRegions(), run.getWishes(), run.getStatus(), run.getPauseReason(),
                    run.getActiveKey() != null, run.getDishes().size(), counts,
                    withDishes ? run.getDishes().stream().map(DishState::of).toList() : null, run.getCreatedAt(), run.getFinishedAt());
        }
    }

    public record DishState(String id, String name, String region, DishStatus status, Long recipeId, boolean retryable, String problem) {

        static DishState of(StarterRecipeRun.Dish dish) {
            return new DishState(dish.getDishId(), dish.getName(), dish.getRegion(), dish.getStatus(), dish.getRecipeId(),
                    dish.isRetryable(), dish.getProblem());
        }
    }

    /**
     * What a run measured: how the app copes with many recipes at once.
     *
     * @param seconds          from the start to the end, or to now
     * @param slowedDown       provider calls refused because of too many requests
     * @param retries          requests sent again
     * @param secondModel      requests answered by another model than the first choice
     */
    public record Numbers(long seconds, double recipesPerMinute, List<Stage> stages, long aiRequests, long failedRequests,
                          long slowedDown, long retries, long secondModel, long files, long storedBytes, long creditsSpent,
                          double dollars) {
    }

    /** Times in seconds; null when nothing was measured. */
    public record Stage(String name, int count, Long typicalWait, Long slowestWait, Long typicalWork, Long slowestWork) {
    }
}
