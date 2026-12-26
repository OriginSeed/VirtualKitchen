package com.processVisualisation.virtualKitchen.ai.assistant;

import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantScope;
import com.processVisualisation.virtualKitchen.ai.assistant.model.AssistantThread;
import com.processVisualisation.virtualKitchen.ai.assistant.profile.HealthProfileController;
import com.processVisualisation.virtualKitchen.ai.assistant.profile.HealthProfileService;
import com.processVisualisation.virtualKitchen.ai.assistant.profile.UserHealthProfile;
import com.processVisualisation.virtualKitchen.ai.assistant.search.RecipeSearchController;
import com.processVisualisation.virtualKitchen.ai.assistant.search.RecipeSearchService;
import com.processVisualisation.virtualKitchen.ai.platform.preference.RunModelChoices;
import com.processVisualisation.virtualKitchen.auth.security.JwtService;
import com.processVisualisation.virtualKitchen.auth.security.SecurityConfig;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The assistant, AI search and health-profile endpoints need a signed-in user, and a recipe thread needs read access. */
@WebMvcTest({AssistantController.class, HealthProfileController.class, RecipeSearchController.class})
@Import(SecurityConfig.class)
class AssistantControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtService jwtService;
    @MockitoBean
    private AssistantService assistantService;
    @MockitoBean
    private RunModelChoices runModelChoices;
    @MockitoBean
    private HealthProfileService healthProfileService;
    @MockitoBean
    private RecipeSearchService recipeSearchService;

    @Test
    void signedOut_isRefused() throws Exception {
        mockMvc.perform(get("/api/v1/assistant/threads").param("scope", "GLOBAL")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/assistant/threads/messages").contentType(MediaType.APPLICATION_JSON)
                .content("{\"scope\":\"GLOBAL\",\"text\":\"hi\"}")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/users/me/health-profile")).andExpect(status().isUnauthorized());
        verifyNoInteractions(assistantService, healthProfileService);
    }

    @Test
    void signedIn_readsOwnThread() throws Exception {
        AssistantThread thread = new AssistantThread();
        thread.setScope(AssistantScope.GLOBAL);
        when(assistantService.thread(7L, AssistantScope.GLOBAL, null, null)).thenReturn(thread);

        mockMvc.perform(get("/api/v1/assistant/threads").param("scope", "GLOBAL").with(user(7L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope").value("GLOBAL"));
    }

    @Test
    void someoneElsesPrivateRecipeThread_isForbidden() throws Exception {
        when(assistantService.thread(eq(7L), eq(AssistantScope.RECIPE), eq(99L), any()))
                .thenThrow(new RecipeAccessDeniedException("You can't open this recipe"));

        mockMvc.perform(get("/api/v1/assistant/threads").param("scope", "RECIPE").param("recipeId", "99").with(user(7L)))
                .andExpect(status().isForbidden());
    }

    @Test
    void blankMessage_isRejectedBeforeAnyAiCall() throws Exception {
        mockMvc.perform(post("/api/v1/assistant/threads/messages").with(user(7L)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"scope\":\"GLOBAL\",\"text\":\"  \"}")).andExpect(status().isBadRequest());
        verifyNoInteractions(runModelChoices, assistantService);
    }

    @Test
    void creatorPreferences_areValidatedBeforeAnyAiCall() throws Exception {
        mockMvc.perform(post("/api/v1/assistant/threads/messages").with(user(7L)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"scope\":\"CREATE\",\"text\":\"Biryani\",\"preferences\":{\"servings\":0}}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(runModelChoices, assistantService);

        AssistantThread thread = new AssistantThread();
        thread.setScope(AssistantScope.CREATE);
        when(assistantService.thread(7L, AssistantScope.CREATE, null, "new-1")).thenReturn(thread);
        mockMvc.perform(get("/api/v1/assistant/threads").param("scope", "CREATE").param("conversationId", "new-1").with(user(7L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope").value("CREATE"));
    }

    @Test
    void recipeSearch_isForTheCaller_andNeedsAQuestion() throws Exception {
        String search = "/api/v1/assistant/recipe-search";
        mockMvc.perform(post(search).contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"soup\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(search).with(user(7L)).contentType(MediaType.APPLICATION_JSON).content("{\"question\":\" \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(recipeSearchService);

        when(recipeSearchService.search(7L, "soup", "r1")).thenReturn(new RecipeSearchService.Result("One soup.",
                List.of(new RecipeSearchService.Match(3L, "Tomato soup", true, "Warm and quick"))));
        mockMvc.perform(post(search).with(user(7L)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"soup\",\"requestId\":\"r1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.matches[0].recipeId").value(3));
    }

    @Test
    void healthProfile_isTheCallersOwn() throws Exception {
        UserHealthProfile profile = new UserHealthProfile();
        profile.setUserId(7L);
        profile.setAllergies(List.of("peanuts"));
        when(healthProfileService.save(eq(7L), any())).thenReturn(profile);

        mockMvc.perform(put("/api/v1/users/me/health-profile").with(user(7L)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allergies\":[\"peanuts\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allergies[0]").value("peanuts"));
    }

    private static RequestPostProcessor user(Long id) {
        return authentication(new UsernamePasswordAuthenticationToken(id, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
