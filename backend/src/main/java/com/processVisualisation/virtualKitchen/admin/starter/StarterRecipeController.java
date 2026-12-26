package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.FindDishesRequest;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.Numbers;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.RetryRequest;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.Run;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.Settings;
import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeDtos.StartRunRequest;
import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Admin API for starter recipes: AI names the best-known dishes of a place, makes them all and publishes them.
 * <p>
 * ADMIN only: enforced by the {@code /api/v1/admin/**} rule in {@code SecurityConfig} and again here via
 * {@link CurrentUser#requireAdmin()}. A run goes on by itself after 202; {@code GET /runs/{id}} reports how far it is.
 */
@RestController
@RequestMapping("/api/v1/admin/starter-recipes")
public class StarterRecipeController {

    private final StarterRecipeRunService runs;
    private final StarterRunNumbers numbers;

    public StarterRecipeController(StarterRecipeRunService runs, StarterRunNumbers numbers) {
        this.runs = runs;
        this.numbers = numbers;
    }

    /** Whether a run can be started here, and what it costs. */
    @GetMapping("/settings")
    public ApiResponse<Settings> settings() {
        return build(runs.settings(CurrentUser.requireAdmin()), "Starter recipes");
    }

    @PostMapping("/dishes")
    public ApiResponse<List<DishSuggestionService.Dish>> findDishes(@Valid @RequestBody FindDishesRequest request) {
        return build(runs.findDishes(CurrentUser.requireAdmin(), request), "Dishes found");
    }

    @PostMapping("/runs")
    public ResponseEntity<ApiResponse<Run>> start(@Valid @RequestBody StartRunRequest request) {
        Long adminId = CurrentUser.requireAdmin();
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(build(Run.of(runs.start(adminId, request), true), "Run started"));
    }

    /** The latest runs, newest first, without their dishes. */
    @GetMapping("/runs")
    public ApiResponse<List<Run>> latest() {
        CurrentUser.requireAdmin();
        return build(runs.latest().stream().map(run -> Run.of(run, false)).toList(), "Runs");
    }

    @GetMapping("/runs/{runId}")
    public ApiResponse<Run> get(@PathVariable String runId) {
        CurrentUser.requireAdmin();
        return build(Run.of(runs.get(runId), true), "Run");
    }

    /** What the run measured: times, provider limits, files and cost. */
    @GetMapping("/runs/{runId}/numbers")
    public ApiResponse<Numbers> numbers(@PathVariable String runId) {
        CurrentUser.requireAdmin();
        return build(numbers.of(runs.get(runId)), "Run numbers");
    }

    @PostMapping("/runs/{runId}/stop")
    public ApiResponse<Run> stop(@PathVariable String runId) {
        CurrentUser.requireAdmin();
        return build(Run.of(runs.stop(runId), true), "Run stopped");
    }

    @PostMapping("/runs/{runId}/continue")
    public ApiResponse<Run> resume(@PathVariable String runId) {
        CurrentUser.requireAdmin();
        return build(Run.of(runs.resume(runId), true), "Run continued");
    }

    @PostMapping("/runs/{runId}/retry")
    public ApiResponse<Run> retry(@PathVariable String runId, @Valid @RequestBody(required = false) RetryRequest request) {
        CurrentUser.requireAdmin();
        return build(Run.of(runs.retry(runId, request == null ? null : request.dishId()), true), "Trying again");
    }

    @PostMapping("/runs/{runId}/make-private")
    public ApiResponse<Run> makePrivate(@PathVariable String runId) {
        CurrentUser.requireAdmin();
        return build(Run.of(runs.makePrivate(runId), true), "Recipes made private");
    }

    private static <T> ApiResponse<T> build(T data, String message) {
        return ApiResponse.<T>builder().success(true).message(message).data(data).timestamp(LocalDateTime.now()).build();
    }
}
