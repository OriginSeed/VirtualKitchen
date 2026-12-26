package com.processVisualisation.virtualKitchen.admin.starter;

import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One starter run: the dishes an admin chose, and how far each has come. {@link StarterRecipeRunner} moves them on; it
 * keeps nothing in memory that isn't here, so a run goes on after a restart.
 */
@Data
@NoArgsConstructor
@Document(collection = "starter_recipe_run")
public class StarterRecipeRun {

    /** The {@link #activeKey} of the one run that is going on. */
    public static final String ACTIVE = "starter-recipes";

    public enum Status {
        RUNNING,
        /** Not enough credits for the next recipe; {@link #pauseReason} says so. */
        PAUSED,
        /** No further recipe starts. Those in progress are still finished. */
        STOPPED,
        FINISHED
    }

    public enum DishStatus {
        WAITING(false),
        /** AI writes the recipe text. */
        WRITING(true),
        /** AI turns the text into steps, which are saved and approved. */
        STEPS(true),
        /** Pictures and voice. */
        MEDIA(true),
        PUBLISHED(false),
        /** The recipe exists but did not pass the checks, so it stayed private. */
        NEEDS_LOOK(false),
        FAILED(false),
        /** Was published, and taken back by the admin. */
        MADE_PRIVATE(false);

        private final boolean inProgress;

        DishStatus(boolean inProgress) {
            this.inProgress = inProgress;
        }

        public boolean isInProgress() {
            return inProgress;
        }
    }

    /** The id the page gave the request, so sending it twice starts one run. */
    @Id
    private String id;

    @Indexed
    private Long startedBy;
    private String country;
    private List<String> regions = new ArrayList<>();
    private String wishes;

    private Status status;
    private String pauseReason;

    /** {@link #ACTIVE} while there is something left to do, else unset: the unique index allows one run at a time. */
    @Indexed(unique = true, sparse = true)
    private String activeKey;

    /** The server moving the run on, and until when it may; another one takes over after that. */
    private String leaseOwner;
    private Instant leaseUntil;

    private List<Dish> dishes = new ArrayList<>();

    private Instant createdAt;
    private Instant updatedAt;
    private Instant finishedAt;

    @Data
    @NoArgsConstructor
    public static class Dish {
        private String dishId;
        private String name;
        private String region;
        private String description;

        private DishStatus status = DishStatus.WAITING;
        private Long recipeId;
        private String workflowId;

        /** The one automatic retry was used. */
        private boolean retried;
        /** "Try failed again" can help: something didn't work, rather than the recipe not being good enough. */
        private boolean retryable;
        /** Why it failed or needs a look, for the admin. */
        private String problem;
        /** The server process that started the work it is waiting for; another one means a restart cut it off. */
        private String startedOn;

        /** How often it went back to waiting because the system was busy, and until when it waits. */
        private int postponed;
        private Instant notBefore;

        /** When it last entered each status, by the status' name. */
        private Map<String, Instant> enteredAt = new LinkedHashMap<>();

        public Dish(String dishId, String name, String region, String description) {
            this.dishId = dishId;
            this.name = name;
            this.region = region;
            this.description = description;
        }

        public void moveTo(DishStatus next, Instant now) {
            status = next;
            enteredAt.put(next.name(), now);
        }

        /** Puts it back in the queue, for longer each time: writing the text again costs credits each time too. */
        public void postpone(Instant now) {
            postponed++;
            notBefore = now.plusSeconds(Math.min(postponed * 30L, 300));
            moveTo(DishStatus.WAITING, now);
        }

        public boolean canStart(Instant now) {
            return status == DishStatus.WAITING && (notBefore == null || !notBefore.isAfter(now));
        }

        /** Makes it as good as new for another try; what it has already (recipe, workflow) is used again. */
        public void startOver() {
            retried = false;
            retryable = false;
            problem = null;
            postponed = 0;
            notBefore = null;
        }

        public Instant enteredStatusAt() {
            return enteredAt.get(status.name());
        }
    }

    public long count(DishStatus wanted) {
        return dishes.stream().filter(dish -> dish.getStatus() == wanted).count();
    }

    public long inProgress() {
        return dishes.stream().filter(dish -> dish.getStatus().isInProgress()).count();
    }
}
