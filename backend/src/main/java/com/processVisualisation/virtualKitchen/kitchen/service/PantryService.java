package com.processVisualisation.virtualKitchen.kitchen.service;

import com.processVisualisation.virtualKitchen.common.concurrent.KeyedLocks;
import com.processVisualisation.virtualKitchen.common.concurrent.OncePerRequest;
import com.processVisualisation.virtualKitchen.kitchen.dto.InventoryRequestDTO;
import com.processVisualisation.virtualKitchen.kitchen.dto.InventoryResponseDTO;
import com.processVisualisation.virtualKitchen.kitchen.model.Inventory;
import com.processVisualisation.virtualKitchen.kitchen.model.Kitchen;
import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import com.processVisualisation.virtualKitchen.store.model.ItemType;
import com.processVisualisation.virtualKitchen.store.repository.EquipmentRepository;
import com.processVisualisation.virtualKitchen.store.repository.IngredientRepository;
import com.processVisualisation.virtualKitchen.store.units.UnitConversionService;
import com.processVisualisation.virtualKitchen.store.units.UnitType;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.stream.Collectors;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/**
 * What a user says they have in their own kitchen: adding catalog items, changing an amount and removing an item.
 * Every change answers with the whole pantry, so the caller shows what is stored. Callers check first that the
 * kitchen is the user's ({@link KitchenAccess}); every query here is limited to that kitchen.
 */
@Service
public class PantryService {

    private static final Logger log = LoggerFactory.getLogger(PantryService.class);

    /** One catalog item and how much of it the user has. Equipment is always counted. */
    public record NewItem(ItemType itemType, Long itemId, double quantity, UnitType unit) {}

    private final InventoryService inventory;
    private final IngredientRepository ingredients;
    private final EquipmentRepository equipment;
    private final UnitConversionService units;
    private final MongoTemplate mongoTemplate;
    /** Changes to one kitchen's pantry run one after another: an amount is added in the unit the item has just then. */
    private final KeyedLocks locks = new KeyedLocks();
    /** Adding the same list again because the answer never arrived must not add it twice. */
    private final OncePerRequest<Boolean> additions = new OncePerRequest<>(Duration.ofMinutes(30));

    public PantryService(InventoryService inventory, IngredientRepository ingredients, EquipmentRepository equipment,
                         UnitConversionService units, MongoTemplate mongoTemplate) {
        this.inventory = inventory;
        this.ingredients = ingredients;
        this.equipment = equipment;
        this.units = units;
        this.mongoTemplate = mongoTemplate;
    }

    /**
     * Adds items to the kitchen; one that is already there gets the new amount on top. Everything is checked before
     * anything is stored, so a list with a mistake in it changes nothing.
     *
     * @param requestId the client's id for this request; sent again, it adds nothing more (may be null)
     * @throws IllegalArgumentException when an item is no longer in the catalog
     */
    public List<InventoryResponseDTO> add(Kitchen kitchen, String requestId, List<NewItem> items) {
        if (requestId == null || requestId.isBlank()) {
            store(kitchen, items);
        } else {
            additions.run(kitchen.getId() + ":" + requestId, () -> store(kitchen, items));
        }
        return inventory.getByKitchen(kitchen.getId());
    }

    private boolean store(Kitchen kitchen, List<NewItem> items) {
        requireInCatalog(items);
        synchronized (locks.of(kitchen.getId())) {
            inventory.addAll(items.stream().map(item -> toRequest(kitchen, item)).toList());
        }
        log.info("event=pantry_items_added kitchenId={} itemCount={}", kitchen.getId(), items.size());
        return true;
    }

    /**
     * Sets how much of an item is in the kitchen.
     *
     * @throws NoSuchElementException when the kitchen has no such row
     */
    public List<InventoryResponseDTO> setAmount(Kitchen kitchen, Long inventoryId, double quantity, UnitType unit) {
        synchronized (locks.of(kitchen.getId())) {
            changeAmount(kitchen, inventoryId, quantity, unit);
        }
        log.info("event=pantry_item_set kitchenId={} inventoryId={}", kitchen.getId(), inventoryId);
        return inventory.getByKitchen(kitchen.getId());
    }

    private void changeAmount(Kitchen kitchen, Long inventoryId, double quantity, UnitType unit) {
        Inventory row = mongoTemplate.findOne(rowOf(kitchen, inventoryId), Inventory.class);
        if (row == null) {
            throw new NoSuchElementException("Pantry item not found: " + inventoryId);
        }
        UnitType newUnit = row.getItemType() == ItemType.EQUIPMENT ? UnitType.COUNT : unit;
        Update update = new Update().set("quantity", quantity).set("unit", newUnit).set("lastUpdated", LocalDateTime.now());
        if (row.getReservedQuantity() > 0 && row.getUnit() != null && row.getUnit() != newUnit) {
            // What a recipe order holds is stored in the row's unit, so it moves to the new one with it.
            Ingredient ingredient = ingredients.findById(row.getItemId()).orElse(null);
            update.set("reservedQuantity",
                    units.convert(row.getReservedQuantity(), row.getUnit().name(), newUnit, ingredient).value());
        }
        mongoTemplate.updateFirst(rowOf(kitchen, inventoryId), update, Inventory.class);
    }

    /** Takes an item out of the kitchen; one that is already gone is not an error. */
    public List<InventoryResponseDTO> remove(Kitchen kitchen, Long inventoryId) {
        long removed = mongoTemplate.remove(rowOf(kitchen, inventoryId), Inventory.class).getDeletedCount();
        log.info("event=pantry_item_removed kitchenId={} inventoryId={} removed={}", kitchen.getId(), inventoryId, removed);
        return inventory.getByKitchen(kitchen.getId());
    }

    private static Query rowOf(Kitchen kitchen, Long inventoryId) {
        return Query.query(where("_id").is(inventoryId).and("kitchenId").is(kitchen.getId()));
    }

    private void requireInCatalog(List<NewItem> items) {
        Set<Long> ingredientIds = idsOf(items, ItemType.INGREDIENT);
        Set<Long> equipmentIds = idsOf(items, ItemType.EQUIPMENT);
        boolean known = (ingredientIds.isEmpty() || ingredients.findAllById(ingredientIds).size() == ingredientIds.size())
                && (equipmentIds.isEmpty() || equipment.findAllById(equipmentIds).size() == equipmentIds.size());
        if (!known) {
            throw new IllegalArgumentException("One of these items is no longer in the list. Please pick it again.");
        }
    }

    private static Set<Long> idsOf(List<NewItem> items, ItemType type) {
        return items.stream().filter(item -> item.itemType() == type).map(NewItem::itemId).collect(Collectors.toSet());
    }

    private static InventoryRequestDTO toRequest(Kitchen kitchen, NewItem item) {
        InventoryRequestDTO request = new InventoryRequestDTO();
        request.setUserId(kitchen.getOwnerId());
        request.setKitchenId(kitchen.getId());
        request.setItemType(item.itemType());
        request.setItemId(item.itemId());
        request.setQuantity(item.quantity());
        request.setUnit(item.itemType() == ItemType.EQUIPMENT ? UnitType.COUNT : item.unit());
        return request;
    }
}
