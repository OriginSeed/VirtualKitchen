package com.processVisualisation.virtualKitchen.store.service;

import com.processVisualisation.virtualKitchen.common.persistence.SequenceGeneratorService;
import com.processVisualisation.virtualKitchen.store.dto.EquipmentRequestDTO;
import com.processVisualisation.virtualKitchen.store.dto.IngredientRequestDTO;
import com.processVisualisation.virtualKitchen.store.dto.IngredientUpdateDTO;
import com.processVisualisation.virtualKitchen.store.exception.CatalogNameTakenException;
import com.processVisualisation.virtualKitchen.store.mapper.EquipmentMapper;
import com.processVisualisation.virtualKitchen.store.mapper.IngredientMapper;
import com.processVisualisation.virtualKitchen.store.model.Equipment;
import com.processVisualisation.virtualKitchen.store.model.Ingredient;
import com.processVisualisation.virtualKitchen.store.repository.EquipmentRepository;
import com.processVisualisation.virtualKitchen.store.repository.IngredientRepository;
import com.processVisualisation.virtualKitchen.store.units.UnitType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The catalog never holds one thing twice under names that differ only in capitals or spaces around them. */
@ExtendWith(MockitoExtension.class)
class CatalogNamesTest {

    @Mock
    private IngredientRepository ingredients;
    @Mock
    private EquipmentRepository equipment;
    @Mock
    private SequenceGeneratorService sequence;
    @Mock
    private ApplicationEventPublisher events;
    @Spy
    private IngredientMapper ingredientMapper;
    @Spy
    private EquipmentMapper equipmentMapper;
    @InjectMocks
    private IngredientService ingredientService;
    @InjectMocks
    private EquipmentService equipmentService;

    @BeforeEach
    void savesReturnWhatWasSaved() {
        lenient().when(ingredients.save(any())).thenAnswer(call -> call.getArgument(0));
        lenient().when(equipment.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void addingATakenName_isRefused() {
        when(ingredients.findByNameIgnoreCase("tomato")).thenReturn(List.of(ingredient(1L, "Tomato")));
        when(equipment.findByNameIgnoreCase("wok")).thenReturn(List.of(equipment(2L, "Wok")));
        IngredientRequestDTO tomato = new IngredientRequestDTO();
        tomato.setName(" tomato ");
        EquipmentRequestDTO wok = new EquipmentRequestDTO();
        wok.setName("wok");

        assertThrows(CatalogNameTakenException.class, () -> ingredientService.createIngredient(tomato));
        assertThrows(CatalogNameTakenException.class, () -> equipmentService.create(wok));
        verify(ingredients, never()).save(any());
        verify(equipment, never()).save(any());
    }

    @Test
    void updating_keepsItsOwnName_andTheCategoryAndPictureWhenNoneIsGiven() {
        Ingredient tomato = ingredient(1L, "Tomato");
        tomato.setCategory("vegetables");
        tomato.setImageUrl("https://images.test/tomato.png");
        when(ingredients.findById(1L)).thenReturn(Optional.of(tomato));
        when(ingredients.findByNameIgnoreCase("tomato")).thenReturn(List.of(tomato));
        IngredientUpdateDTO update = new IngredientUpdateDTO();
        update.setName("tomato");
        update.setDefaultUnit(UnitType.GRAM);

        assertEquals("vegetables", ingredientService.updateIngredient(1L, update).getCategory());
        assertEquals("tomato", tomato.getName());
        assertEquals("https://images.test/tomato.png", tomato.getImageUrl());
    }

    @Test
    void renamingEquipment_keepsItsPicture() {
        Equipment wok = equipment(2L, "Wok");
        wok.setImageUrl("https://images.test/wok.png");
        when(equipment.findById(2L)).thenReturn(Optional.of(wok));
        when(equipment.findByNameIgnoreCase("Carbon steel wok")).thenReturn(List.of());
        EquipmentRequestDTO update = new EquipmentRequestDTO();
        update.setName("Carbon steel wok");

        assertEquals("https://images.test/wok.png", equipmentService.update(2L, update).getImageUrl());
        assertEquals("Carbon steel wok", wok.getName());
    }

    private static Ingredient ingredient(Long id, String name) {
        Ingredient ingredient = new Ingredient();
        ingredient.setId(id);
        ingredient.setName(name);
        return ingredient;
    }

    private static Equipment equipment(Long id, String name) {
        Equipment item = new Equipment();
        item.setId(id);
        item.setName(name);
        return item;
    }
}
