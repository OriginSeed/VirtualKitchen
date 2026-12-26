package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.DishChoice;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.FindDishesRequest;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.StartRunRequest;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Dish;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.DishStatus;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Status;
import com.processVisualisation.virtualKitchen.ai.recipe.narration.NarrationProperties;
import com.processVisualisation.virtualKitchen.recipe.model.Visibility;
import com.processVisualisation.virtualKitchen.recipe.service.RecipeTemplateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** {@link StarterRecipeRunService}: what the admin's buttons do, and when they are refused. */
class StarterRecipeRunServiceTest {

    private static final Long ADMIN = 7L;

    private final StarterRecipeRunStore store = mock(StarterRecipeRunStore.class);
    private final DishSuggestionService suggestions = mock(DishSuggestionService.class);
    private final PublicRecipeNames publicNames = mock(PublicRecipeNames.class);
    private final StarterRecipeCredits credits = mock(StarterRecipeCredits.class);
    private final StarterRecipeProperties properties = new StarterRecipeProperties();
    private final NarrationProperties narration = new NarrationProperties();
    private final RecipeTemplateService recipes = mock(RecipeTemplateService.class);
    private final StarterRecipeRunService service = new StarterRecipeRunService(store, suggestions, publicNames, credits,
            properties, narration, recipes);

    @BeforeEach
    void setUp() {
        narration.getStorage().setType("supabase");
        credits(1000);
    }

    // --- setup ---------------------------------------------------------------------------------

    @Test
    void voiceSavedOnThisComputerOnlyBlocksARun() {
        narration.getStorage().setType("filesystem");
        assertThat(service.settings(ADMIN).problem()).contains("NARRATION_STORAGE");
        assertThatThrownBy(() -> service.start(ADMIN, request("Avial"))).hasMessageContaining("NARRATION_STORAGE");
        assertThatThrownBy(() -> service.findDishes(ADMIN, find(1, List.of()))).hasMessageContaining("NARRATION_STORAGE");
        verifyNoInteractions(suggestions);
    }

    @Test
    void voiceSavedOnAServerOthersReachIsFine() {
        narration.getStorage().setType("filesystem");
        narration.getStorage().getFilesystem().setPublicBaseUrl("https://kitchen.example");
        assertThat(service.settings(ADMIN).problem()).isNull();
    }

    @Test
    void switchedOff_nothingStarts() {
        properties.setEnabled(false);
        assertThatThrownBy(() -> service.start(ADMIN, request("Avial"))).hasMessageContaining("switched off");
    }

    @Test
    void theSearchIsLimitedToWhatOneRunCanMake() {
        assertThatThrownBy(() -> service.findDishes(ADMIN, find(51, List.of("Kerala", "Punjab")))).hasMessageContaining("102");
        service.findDishes(ADMIN, find(50, List.of("Kerala", "Punjab", " kerala ")));
        verify(suggestions).find(ADMIN, "India", List.of("Kerala", "Punjab"), 50, null, "request-1");
    }

    // --- starting ------------------------------------------------------------------------------

    @Test
    void aRunIsStoredWithEveryDishWaiting() {
        service.start(ADMIN, request("Avial", "Puttu", " avial "));
        ArgumentCaptor<StarterRecipeRun> stored = ArgumentCaptor.forClass(StarterRecipeRun.class);
        verify(store).insert(stored.capture());
        StarterRecipeRun run = stored.getValue();
        assertThat(run.getId()).isEqualTo("request-1");
        assertThat(run.getStartedBy()).isEqualTo(ADMIN);
        assertThat(run.getStatus()).isEqualTo(Status.RUNNING);
        assertThat(run.getActiveKey()).isEqualTo(StarterRecipeRun.ACTIVE);
        assertThat(run.getDishes()).extracting(Dish::getName).containsExactly("Avial", "Puttu");
        assertThat(run.count(DishStatus.WAITING)).isEqualTo(2);
    }

    @Test
    void theSameRequestAgainStartsNothing() {
        StarterRecipeRun existing = run(Status.RUNNING);
        assertThat(service.start(ADMIN, request("Avial"))).isSameAs(existing);
        verify(store, never()).insert(any());
    }

    @Test
    void whileAnotherRunGoesOn_noneStarts() {
        doThrow(new DuplicateKeyException("activeKey")).when(store).insert(any());
        assertThatThrownBy(() -> service.start(ADMIN, request("Avial"))).hasMessage(StarterRecipeRunService.ANOTHER_RUN);
    }

    @Test
    void refusesWhatIsPublicAlready_tooMany_andNoCredits() {
        when(publicNames.all()).thenReturn(List.of("Avial"));
        assertThatThrownBy(() -> service.start(ADMIN, request("AVIAL"))).hasMessageContaining("already public");

        String[] many = IntStream.range(0, 101).mapToObj(i -> "Dish " + i).toArray(String[]::new);
        assertThatThrownBy(() -> service.start(ADMIN, request(many))).hasMessageContaining("at most 100");

        credits(6);
        assertThatThrownBy(() -> service.start(ADMIN, request("Puttu"))).hasMessageContaining("up to 7 credits");
        verify(store, never()).insert(any());
    }

    // --- stop, continue, try again ---------------------------------------------------------------

    @Test
    void stopLeavesAClosedRunAlone() {
        run(Status.FINISHED).setActiveKey(null);
        service.stop("run");
        verify(store, never()).changeStatus(any(), any(), any(), any());
    }

    @Test
    void continuingNeedsDishesThatWait() {
        run(Status.STOPPED, dish(DishStatus.PUBLISHED, false));
        assertThatThrownBy(() -> service.resume("run")).hasMessageContaining("started already");

        run(Status.PAUSED, dish(DishStatus.WAITING, false));
        when(store.changeStatus("run", List.of(Status.PAUSED, Status.STOPPED), Status.RUNNING, null)).thenReturn(true);
        service.resume("run");

        when(store.changeStatus(any(), any(), any(), any())).thenThrow(new DuplicateKeyException("activeKey"));
        assertThatThrownBy(() -> service.resume("run")).hasMessage(StarterRecipeRunService.ANOTHER_RUN);
    }

    @Test
    void tryingAgainInAFinishedRunReopensIt() {
        Dish noVoice = dish(DishStatus.NEEDS_LOOK, true);
        noVoice.setWorkflowId("wf");
        noVoice.setRetried(true);
        Dish noText = dish(DishStatus.FAILED, true);
        Dish duplicate = dish(DishStatus.NEEDS_LOOK, false);
        StarterRecipeRun run = run(Status.FINISHED, noVoice, noText, duplicate);
        run.setActiveKey(null);
        when(store.reopen(run, Status.RUNNING)).thenReturn(true);

        service.retry("run", null);
        assertThat(noVoice.getStatus()).isEqualTo(DishStatus.STEPS);
        assertThat(noVoice.isRetried()).isFalse();
        assertThat(noVoice.getStartedOn()).isEqualTo(StarterRecipeRunner.SERVER_ID);
        assertThat(noText.getStatus()).isEqualTo(DishStatus.WRITING);
        assertThat(duplicate.getStatus()).isEqualTo(DishStatus.NEEDS_LOOK);
        verify(store, never()).saveDish(any(), any());
    }

    @Test
    void tryingOneAgainWhileTheRunGoesOnChangesOnlyThatDish() {
        Dish first = dish(DishStatus.FAILED, true);
        Dish second = dish(DishStatus.FAILED, true);
        run(Status.STOPPED, first, second);
        when(store.changeStatus(eq("run"), any(), eq(Status.STOPPED), any())).thenReturn(true);

        service.retry("run", second.getDishId());
        verify(store, times(1)).saveDish("run", second);
        assertThat(first.getStatus()).isEqualTo(DishStatus.FAILED);
        verify(store, never()).reopen(any(), any());
    }

    @Test
    void tryingAgainIsRefusedWithoutAReasonOrCredits() {
        run(Status.FINISHED, dish(DishStatus.NEEDS_LOOK, false));
        assertThatThrownBy(() -> service.retry("run", null)).hasMessageContaining("nothing to try again");

        run(Status.FINISHED, dish(DishStatus.FAILED, true), dish(DishStatus.FAILED, true));
        credits(13);
        assertThatThrownBy(() -> service.retry("run", null)).hasMessageContaining("14 credits");
    }

    // --- taking back ---------------------------------------------------------------------------

    @Test
    void makingPrivateTakesBackOnlyWhatTheRunPublished() {
        Dish published = dish(DishStatus.PUBLISHED, false);
        Dish deleted = dish(DishStatus.PUBLISHED, false);
        deleted.setRecipeId(71L);
        Dish failed = dish(DishStatus.FAILED, true);
        run(Status.FINISHED, published, deleted, failed).setActiveKey(null);
        when(recipes.updateVisibility(71L, ADMIN, Visibility.PRIVATE)).thenThrow(new NoSuchElementException());

        service.makePrivate("run");
        verify(recipes).updateVisibility(70L, ADMIN, Visibility.PRIVATE);
        assertThat(published.getStatus()).isEqualTo(DishStatus.MADE_PRIVATE);
        assertThat(deleted.getStatus()).isEqualTo(DishStatus.MADE_PRIVATE);
        assertThat(failed.getStatus()).isEqualTo(DishStatus.FAILED);
    }

    @Test
    void makingPrivateWaitsForTheRunToEnd() {
        run(Status.RUNNING, dish(DishStatus.PUBLISHED, false));
        assertThatThrownBy(() -> service.makePrivate("run")).hasMessageContaining("Stop it first");
        verify(recipes, never()).updateVisibility(any(), any(), any());
    }

    @Test
    void anUnknownRunIsNotFound() {
        assertThatThrownBy(() -> service.get("nope")).isInstanceOf(NoSuchElementException.class);
    }

    // --- helpers -------------------------------------------------------------------------------

    private StarterRecipeRun run(Status status, Dish... dishes) {
        StarterRecipeRun run = new StarterRecipeRun();
        run.setId("run");
        run.setStartedBy(ADMIN);
        run.setStatus(status);
        run.setActiveKey(StarterRecipeRun.ACTIVE);
        run.setDishes(new ArrayList<>(List.of(dishes)));
        when(store.find("run")).thenReturn(Optional.of(run));
        when(store.find("request-1")).thenReturn(Optional.of(run));
        return run;
    }

    private static int nextDish = 0;

    private static Dish dish(DishStatus status, boolean retryable) {
        Dish dish = new Dish("d" + nextDish++, "Avial", null, null);
        dish.setRecipeId(70L);
        dish.setRetryable(retryable);
        dish.moveTo(status, Instant.now());
        return dish;
    }

    private void credits(int available) {
        when(credits.prices(ADMIN)).thenReturn(new StarterRecipeCredits.Prices(7, 1, available));
    }

    private static StartRunRequest request(String... names) {
        return new StartRunRequest("request-1", "India", List.of("Kerala"), null,
                java.util.Arrays.stream(names).map(name -> new DishChoice("Kerala", name, null)).toList());
    }

    private static FindDishesRequest find(int perRegion, List<String> regions) {
        return new FindDishesRequest("request-1", "India", regions, perRegion, " ");
    }
}
