package com.processVisualisation.virtualKitchen.kitchen.dto;

import com.processVisualisation.virtualKitchen.store.model.ItemType;
import com.processVisualisation.virtualKitchen.store.units.UnitType;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Response payload returned to clients describing an inventory item's current
 * state, including its kitchen/user scope, item identity and name, quantity,
 * unit, and when it was last updated.
 */
@Data
@Builder
public class InventoryResponseDTO {

    private Long id;
    private Long kitchenId;
    private Long userId;
    private ItemType itemType;
    private Long itemId;
    private String itemName;
    /** The catalog ingredient/equipment image, or null until one is generated. */
    private String imageUrl;
    /** The catalog item's emoji, shown while it has no image. */
    private String icon;
    private double quantity;
    private UnitType unit;
    /** Held for recipe orders awaiting payment or being prepared. */
    private double reservedQuantity;
    /** {@code quantity - reservedQuantity}: what new recipe orders can still use. */
    private double availableQuantity;
    private LocalDateTime lastUpdated;
}
