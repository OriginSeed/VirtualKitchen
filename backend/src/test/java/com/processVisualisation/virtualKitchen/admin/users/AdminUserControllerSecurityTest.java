package com.processVisualisation.virtualKitchen.admin.users;

import com.processVisualisation.virtualKitchen.auth.model.UserStatus;
import com.processVisualisation.virtualKitchen.auth.model.UserType;
import com.processVisualisation.virtualKitchen.auth.security.JwtService;
import com.processVisualisation.virtualKitchen.auth.security.SecurityConfig;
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
import java.util.NoSuchElementException;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Looking users up is for admins only. */
@WebMvcTest(AdminUserController.class)
@Import(SecurityConfig.class)
class AdminUserControllerSecurityTest {

    private static final String SEARCH = "/api/v1/admin/users/search";
    private static final String BODY = "{\"text\":\"asha\",\"page\":0,\"size\":25}";

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private AdminUserService users;
    @MockitoBean
    private JwtService jwtService;

    @Test
    void anAdmin_findsUsers() throws Exception {
        when(users.search("asha", 0, 25)).thenReturn(new AdminUserService.UserPage(List.of(
                new AdminUserService.UserRow(7L, "Asha", "asha@example.test", UserType.USER, UserStatus.ACTIVE, true, null, null)), 1));

        mockMvc.perform(post(SEARCH).contentType(MediaType.APPLICATION_JSON).content(BODY).with(user(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value(7));
    }

    @Test
    void others_areRefused() throws Exception {
        mockMvc.perform(post(SEARCH).contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(SEARCH).contentType(MediaType.APPLICATION_JSON).content(BODY).with(user(2L, "USER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/users/7").with(user(2L, "USER"))).andExpect(status().isForbidden());
        verifyNoInteractions(users);
    }

    @Test
    void anUnknownUser_isNotFound() throws Exception {
        when(users.details(99L)).thenThrow(new NoSuchElementException("No user 99"));

        mockMvc.perform(get("/api/v1/admin/users/99").with(user(1L, "ADMIN"))).andExpect(status().isNotFound());
    }

    private static RequestPostProcessor user(Long id, String role) {
        return authentication(new UsernamePasswordAuthenticationToken(id, null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
