package com.processVisualisation.virtualKitchen.kitchen.service;

import com.mongodb.client.result.DeleteResult;
import com.processVisualisation.virtualKitchen.kitchen.dto.InventoryRequestDTO;
import com.processVisualisation.virtualKitchen.kitchen.model.Inventory;
import com.processVisualisation.virtualKitchen.kitchen.model.Kitchen;
import com.processVisualisation.virtualKitchen.store.model.Equipment;
import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import com.processVisualisation.virtualKitchen.store.model.ItemType;
import com.processVisualisation.virtualKitchen.store.repository.EquipmentRepository;
import com.processVisualisation.virtualKitchen.store.repository.IngredientRepository;
import com.processVisualisation.virtualKitchen.store.units.UnitConversionException;
import com.processVisualisation.virtualKitchen.store.units.UnitConversionService;
import com.processVisualisation.virtualKitchen.store.units.UnitType;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A user's own changes to their pantry. */
class PantryServiceTest {

    private final InventoryService inventory = mock(InventoryService.class);
    private final IngredientRepository ingredients = mock(IngredientRepository.class);
    private final EquipmentRepository equipment = mock(EquipmentRepository.class);
    private final MongoTemplate mongoTemplate = mock(MongoTemplate.class);
    private final PantryService service =
            new PantryService(inventory, ingredients, equipment, UnitConversionService.withDefaults(), mongoTemplate);
    private final Kitchen kitchen = new Kitchen();

    @BeforeEach
    void setUp() {
        kitchen.setId(70L);
        kitchen.setOwnerId(7L);
        when(ingredients.findAllById(any())).thenReturn(List.of(new Ingredient()));
        when(ingredients.findById(any())).thenReturn(Optional.empty());
        when(equipment.findAllById(any())).thenReturn(List.of(new Equipment()));
    }

    @Test
    void addsEachItemToTheOwnersKitchen_andCountsEquipment() {
        service.add(kitchen, null, List.of(
                new PantryService.NewItem(ItemType.INGREDIENT, 101L, 400, UnitType.GRAM),
                new PantryService.NewItem(ItemType.EQUIPMENT, 5L, 2, UnitType.KG)));

        ArgumentCaptor<List<InventoryRequestDTO>> added = ArgumentCaptor.captor();
        verify(inventory).addAll(added.capture());
        assertEquals(List.of(70L, 70L), added.getValue().stream().map(InventoryRequestDTO::getKitchenId).toList());
        assertEquals(List.of(7L, 7L), added.getValue().stream().map(InventoryRequestDTO::getUserId).toList());
        assertEquals(List.of(UnitType.GRAM, UnitType.COUNT), added.getValue().stream().map(InventoryRequestDTO::getUnit).toList());
    }

    @Test
    void theSameRequestSentAgainAddsNothingMore_butAFailedOneCanBeRepeated() {
        List<PantryService.NewItem> items = List.of(new PantryService.NewItem(ItemType.INGREDIENT, 101L, 400, UnitType.GRAM));
        doThrow(new IllegalStateException("database away")).doNothing().when(inventory).addAll(any());

        assertThrows(IllegalStateException.class, () -> service.add(kitchen, "r1", items));
        service.add(kitchen, "r1", items);
        service.add(kitchen, "r1", items);
        verify(inventory, times(2)).addAll(any());

        service.add(kitchen, "r2", items);
        verify(inventory, times(3)).addAll(any());
    }

    @Test
    void aListWithAMistakeInItAddsNothing() {
        PantryService.NewItem item = new PantryService.NewItem(ItemType.INGREDIENT, 101L, 1, UnitType.GRAM);
        when(ingredients.findAllById(any())).thenReturn(List.of());
        assertThrows(IllegalArgumentException.class, () -> service.add(kitchen, null, List.of(item)), "not in the catalog");
        verify(inventory, never()).addAll(any());
    }

    @Test
    void setsTheAmount_onlyInThisKitchen() {
        when(mongoTemplate.findOne(any(Query.class), eq(Inventory.class))).thenReturn(row(ItemType.INGREDIENT, UnitType.KG, 2, 0));

        service.setAmount(kitchen, 9L, 250, UnitType.GRAM);

        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        Document set = captureSet(query);
        assertEquals(new Document("_id", 9L).append("kitchenId", 70L), query.getValue().getQueryObject());
        assertEquals(250.0, set.get("quantity"));
        assertEquals(UnitType.GRAM, set.get("unit"));
        assertFalse(set.containsKey("reservedQuantity"));
    }

    @Test
    void whatAnOrderHoldsFollowsTheNewUnit() {
        when(mongoTemplate.findOne(any(Query.class), eq(Inventory.class))).thenReturn(row(ItemType.INGREDIENT, UnitType.KG, 2, 0.5));

        service.setAmount(kitchen, 9L, 1500, UnitType.GRAM);

        assertEquals(500, ((Number) captureSet(ArgumentCaptor.forClass(Query.class)).get("reservedQuantity")).doubleValue(), 1e-9);
    }

    @Test
    void aRowOfAnotherKitchenIsNotFound() {
        assertThrows(NoSuchElementException.class, () -> service.setAmount(kitchen, 9L, 1, UnitType.GRAM));
        verify(mongoTemplate, never()).updateFirst(any(Query.class), any(Update.class), eq(Inventory.class));
    }

    @Test
    void removesOnlyFromThisKitchen_andTwiceIsFine() {
        when(mongoTemplate.remove(any(Query.class), eq(Inventory.class))).thenReturn(DeleteResult.acknowledged(0));

        service.remove(kitchen, 9L);

        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        verify(mongoTemplate).remove(query.capture(), eq(Inventory.class));
        assertEquals(new Document("_id", 9L).append("kitchenId", 70L), query.getValue().getQueryObject());
        verify(inventory).getByKitchen(70L);
    }

    private Document captureSet(ArgumentCaptor<Query> query) {
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).updateFirst(query.capture(), update.capture(), eq(Inventory.class));
        return (Document) update.getValue().getUpdateObject().get("$set");
    }

    private static Inventory row(ItemType type, UnitType unit, double quantity, double reserved) {
        Inventory row = new Inventory();
        row.setId(9L);
        row.setKitchenId(70L);
        row.setItemType(type);
        row.setItemId(101L);
        row.setQuantity(quantity);
        row.setReservedQuantity(reserved);
        row.setUnit(unit);
        return row;
    }
}
