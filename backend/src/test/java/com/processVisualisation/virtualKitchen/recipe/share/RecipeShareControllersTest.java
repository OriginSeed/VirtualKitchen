package com.processVisualisation.virtualKitchen.recipe.share;

import com.processVisualisation.virtualKitchen.auth.security.JwtService;
import com.processVisualisation.virtualKitchen.auth.security.SecurityConfig;
import com.processVisualisation.virtualKitchen.recipe.exception.RecipeAccessDeniedException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.NoSuchElementException;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Shared recipes open signed out (the read-only view and the link-preview page), while creating a share link
 * needs a signed-in user who can read a public recipe.
 */
@WebMvcTest({RecipeShareController.class, PublicRecipeController.class})
@Import({SecurityConfig.class, ShareUrls.class})
class RecipeShareControllersTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RecipeShareService shareService;
    @MockitoBean
    private PublicRecipeService publicRecipeService;
    @MockitoBean
    private JwtService jwtService;

    private static PublicRecipeDTO recipe(String name, String imageUrl) {
        return new PublicRecipeDTO("tok", "http://localhost:8080/s/r/tok", name, "Rich & creamy", imageUrl, "Asha",
                List.of(new PublicRecipeDTO.Ingredient("Onion", "1", null)), List.of(),
                List.of(new PublicRecipeDTO.Step(1, "Saute", "Cook the onion.", List.of("1 Onion"), "5 min", null)), null);
    }

    @Test
    void publicRecipeOpensSignedOut() throws Exception {
        when(publicRecipeService.get("tok")).thenReturn(recipe("Dal", null));

        mockMvc.perform(get("/api/v1/public/recipes/tok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Dal"))
                .andExpect(jsonPath("$.data.steps[0].action").value("Saute"));
    }

    @Test
    void unknownOrPrivateShareIsNotFound() throws Exception {
        when(publicRecipeService.get("gone")).thenThrow(new NoSuchElementException("Share link not found"));

        mockMvc.perform(get("/api/v1/public/recipes/gone")).andExpect(status().isNotFound());
        mockMvc.perform(get("/s/r/gone"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("noindex")));
    }

    @Test
    void previewPageCarriesEscapedSocialTagsAndRedirectsToTheApp() throws Exception {
        when(publicRecipeService.get("tok")).thenReturn(recipe("<script>alert(1)</script> Dal", "https://img.example/dal.png"));

        mockMvc.perform(get("/s/r/tok"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("property=\"og:image\" content=\"https://img.example/dal.png\"")))
                .andExpect(content().string(containsString("summary_large_image")))
                .andExpect(content().string(containsString("&lt;script&gt;alert(1)&lt;/script&gt; Dal")))
                .andExpect(content().string(not(containsString("<script>alert(1)"))))
                .andExpect(content().string(containsString("href=\"http://localhost:5173/r/tok\"")));
    }

    @Test
    void creatingAShareLinkNeedsSignIn() throws Exception {
        mockMvc.perform(post("/api/v1/process-templates/5/share-link")).andExpect(status().isUnauthorized());
        verifyNoInteractions(shareService);
    }

    @Test
    void signedInUserGetsTheLinkForTheirOwnId() throws Exception {
        when(shareService.getOrCreate(5L, 7L)).thenReturn(new ShareLinkDTO("tok", "s", "a"));

        mockMvc.perform(post("/api/v1/process-templates/5/share-link").with(user(7L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").value("tok"));
        verify(shareService).getOrCreate(5L, 7L);
    }

    @Test
    void privateOrForeignRecipesCantBeShared() throws Exception {
        when(shareService.getOrCreate(5L, 7L)).thenThrow(new RecipeNotPublicException());
        when(shareService.getOrCreate(6L, 7L)).thenThrow(new RecipeAccessDeniedException("no"));

        mockMvc.perform(post("/api/v1/process-templates/5/share-link").with(user(7L))).andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/process-templates/6/share-link").with(user(7L))).andExpect(status().isForbidden());
    }

    private static RequestPostProcessor user(Long userId) {
        return authentication(new UsernamePasswordAuthenticationToken(userId, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
