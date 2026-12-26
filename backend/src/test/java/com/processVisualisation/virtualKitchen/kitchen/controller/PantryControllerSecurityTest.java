package com.processVisualisation.virtualKitchen.kitchen.controller;

import com.processVisualisation.virtualKitchen.auth.security.JwtService;
import com.processVisualisation.virtualKitchen.auth.security.SecurityConfig;
import com.processVisualisation.virtualKitchen.kitchen.dto.InventoryResponseDTO;
import com.processVisualisation.virtualKitchen.kitchen.model.Kitchen;
import com.processVisualisation.virtualKitchen.kitchen.repository.KitchenRepository;
import com.processVisualisation.virtualKitchen.kitchen.service.KitchenAccess;
import com.processVisualisation.virtualKitchen.kitchen.service.PantryService;
import com.processVisualisation.virtualKitchen.store.model.ItemType;
import com.processVisualisation.virtualKitchen.store.units.UnitType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A user can change their own pantry, never someone else's, and only with a real amount. */
@WebMvcTest(PantryController.class)
@Import({SecurityConfig.class, KitchenAccess.class})
class PantryControllerSecurityTest {

    private static final String ITEMS = "/api/v1/pantry/70/items";
    private static final String ADD = "{\"items\":[{\"itemType\":\"INGREDIENT\",\"itemId\":101,\"quantity\":%s,\"unit\":\"GRAM\"}]}";
    private static final String AMOUNT = "{\"quantity\":%s,\"unit\":\"GRAM\"}";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PantryService pantry;

    @MockitoBean
    private KitchenRepository kitchens;

    @MockitoBean
    private JwtService jwtService;

    private final Kitchen kitchen = new Kitchen();

    @BeforeEach
    void setUp() {
        kitchen.setId(70L);
        kitchen.setOwnerId(7L);
        when(kitchens.findById(70L)).thenReturn(Optional.of(kitchen));
    }

    @Test
    void theOwnerAddsChangesAndRemovesItems() throws Exception {
        when(pantry.add(any(), any(), any())).thenReturn(List.of(InventoryResponseDTO.builder().id(9L).itemName("Paneer").quantity(400).build()));

        mockMvc.perform(post(ITEMS).with(user(7L)).contentType(MediaType.APPLICATION_JSON).content(ADD.formatted("400")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].itemName").value("Paneer"));
        mockMvc.perform(put(ITEMS + "/9").with(user(7L)).contentType(MediaType.APPLICATION_JSON).content(AMOUNT.formatted("250")))
                .andExpect(status().isOk());
        mockMvc.perform(delete(ITEMS + "/9").with(user(7L))).andExpect(status().isOk());

        verify(pantry).add(eq(kitchen), any(), eq(List.of(new PantryService.NewItem(ItemType.INGREDIENT, 101L, 400, UnitType.GRAM))));
        verify(pantry).setAmount(kitchen, 9L, 250, UnitType.GRAM);
        verify(pantry).remove(kitchen, 9L);
    }

    @Test
    void someoneElsesPantryIsOutOfReach() throws Exception {
        mockMvc.perform(post(ITEMS).with(user(8L)).contentType(MediaType.APPLICATION_JSON).content(ADD.formatted("400")))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(ITEMS + "/9").with(user(8L)).contentType(MediaType.APPLICATION_JSON).content(AMOUNT.formatted("250")))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(ITEMS + "/9").with(user(8L))).andExpect(status().isForbidden());
        mockMvc.perform(delete(ITEMS + "/9")).andExpect(status().isUnauthorized());
        verifyNoInteractions(pantry);
    }

    @Test
    void anAmountMustBeAboveZeroAndNotAbsurd() throws Exception {
        for (String amount : List.of("0", "-1", "null", "10000000")) {
            mockMvc.perform(post(ITEMS).with(user(7L)).contentType(MediaType.APPLICATION_JSON).content(ADD.formatted(amount)))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(put(ITEMS + "/9").with(user(7L)).contentType(MediaType.APPLICATION_JSON).content(AMOUNT.formatted(amount)))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(post(ITEMS).with(user(7L)).contentType(MediaType.APPLICATION_JSON).content("{\"items\":[]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(pantry);
    }

    private static RequestPostProcessor user(Long userId) {
        return authentication(new UsernamePasswordAuthenticationToken(userId, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
