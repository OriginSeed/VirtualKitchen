package com.processVisualisation.virtualKitchen.kitchen.controller;

import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import com.processVisualisation.virtualKitchen.common.web.InputLimits;
import com.processVisualisation.virtualKitchen.kitchen.dto.InventoryResponseDTO;
import com.processVisualisation.virtualKitchen.kitchen.service.KitchenAccess;
import com.processVisualisation.virtualKitchen.kitchen.service.PantryService;
import com.processVisualisation.virtualKitchen.store.model.ItemType;
import com.processVisualisation.virtualKitchen.store.units.UnitType;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Lets a user keep their own kitchen's pantry up to date, under {@code /api/v1/pantry/{kitchenId}/items}. Only the
 * kitchen's owner (or an admin) gets through; each change answers with the whole pantry as it is now. Reading it is
 * {@link InventoryController#getByKitchen}.
 */
@RestController
@RequestMapping("/api/v1/pantry/{kitchenId}/items")
public class PantryController {

    private static final String MAX_AMOUNT = "1000000";
    private static final String AMOUNT_MESSAGE = "Enter an amount above 0";
    private static final String TOO_MUCH_MESSAGE = "That amount is too large";
    private static final String UNIT_MESSAGE = "Choose a unit";

    /** One catalog item to add. */
    public record AddItem(
            @NotNull(message = "Pick an item from the list") ItemType itemType,
            @NotNull(message = "Pick an item from the list") Long itemId,
            @NotNull(message = AMOUNT_MESSAGE) @Positive(message = AMOUNT_MESSAGE)
            @DecimalMax(value = MAX_AMOUNT, message = TOO_MUCH_MESSAGE) Double quantity,
            @NotNull(message = UNIT_MESSAGE) UnitType unit) {}

    /** @param requestId the client's id for this list, so sending it again doesn't add it twice */
    public record AddRequest(
            @Size(max = InputLimits.ID) String requestId,
            @NotNull(message = "Pick something to add")
            @Size(min = 1, max = 100, message = "Add between 1 and 100 items at a time") List<@Valid @NotNull AddItem> items) {}

    public record AmountRequest(
            @NotNull(message = AMOUNT_MESSAGE) @Positive(message = AMOUNT_MESSAGE)
            @DecimalMax(value = MAX_AMOUNT, message = TOO_MUCH_MESSAGE) Double quantity,
            @NotNull(message = UNIT_MESSAGE) UnitType unit) {}

    private final PantryService pantry;
    private final KitchenAccess kitchenAccess;

    public PantryController(PantryService pantry, KitchenAccess kitchenAccess) {
        this.pantry = pantry;
        this.kitchenAccess = kitchenAccess;
    }

    @PostMapping
    public ApiResponse<List<InventoryResponseDTO>> add(@PathVariable Long kitchenId, @Valid @RequestBody AddRequest request) {
        List<PantryService.NewItem> items = request.items().stream()
                .map(item -> new PantryService.NewItem(item.itemType(), item.itemId(), item.quantity(), item.unit()))
                .toList();
        return build(pantry.add(kitchenAccess.requireAccess(kitchenId), request.requestId(), items), "added");
    }

    @PutMapping("/{inventoryId}")
    public ApiResponse<List<InventoryResponseDTO>> setAmount(@PathVariable Long kitchenId, @PathVariable Long inventoryId,
                                                             @Valid @RequestBody AmountRequest request) {
        return build(pantry.setAmount(kitchenAccess.requireAccess(kitchenId), inventoryId, request.quantity(), request.unit()), "updated");
    }

    @DeleteMapping("/{inventoryId}")
    public ApiResponse<List<InventoryResponseDTO>> remove(@PathVariable Long kitchenId, @PathVariable Long inventoryId) {
        return build(pantry.remove(kitchenAccess.requireAccess(kitchenId), inventoryId), "removed");
    }

    private static <T> ApiResponse<T> build(T data, String message) {
        return ApiResponse.<T>builder().success(true).message(message).data(data).timestamp(LocalDateTime.now()).build();
    }
}
