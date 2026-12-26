package com.processVisualisation.virtualKitchen.admin.starter;

import com.processVisualisation.virtualKitchen.admin.starter.StarterRecipeRun.Dish;
import com.processVisualisation.virtualKitchen.auth.security.JwtService;
import com.processVisualisation.virtualKitchen.auth.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The starter recipes API through the real {@link SecurityConfig}: a run spends money, so nobody but an admin starts one. */
@WebMvcTest(StarterRecipeController.class)
@Import(SecurityConfig.class)
class StarterRecipeControllerSecurityTest {

    private static final String BASE = "/api/v1/admin/starter-recipes";
    private static final String START = """
            {"requestId":"request-1","country":"India","regions":["Kerala"],"dishes":[{"region":"Kerala","name":"Avial"}]}""";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private StarterRecipeRunService runs;

    @MockitoBean
    private StarterRunNumbers numbers;

    @MockitoBean
    private JwtService jwtService;

    @ParameterizedTest
    @CsvSource({"GET,/settings", "POST,/dishes", "POST,/runs", "GET,/runs", "GET,/runs/r1", "GET,/runs/r1/numbers",
            "POST,/runs/r1/stop", "POST,/runs/r1/continue", "POST,/runs/r1/retry", "POST,/runs/r1/make-private"})
    void onlyAdminsGetIn(String method, String path) throws Exception {
        MockHttpServletRequestBuilder call = request(HttpMethod.valueOf(method), BASE + path)
                .contentType(MediaType.APPLICATION_JSON).content(START);
        mockMvc.perform(call).andExpect(status().isUnauthorized());
        mockMvc.perform(call.with(user(2L, "USER"))).andExpect(status().isForbidden());
        verifyNoInteractions(runs, numbers);
    }

    @Test
    void anAdminStartsARunInTheirOwnName() throws Exception {
        when(runs.start(eq(1L), any())).thenReturn(run());
        mockMvc.perform(post(BASE + "/runs").with(user(1L, "ADMIN")).contentType(MediaType.APPLICATION_JSON).content(START))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.id").value("run"))
                .andExpect(jsonPath("$.data.active").value(true))
                .andExpect(jsonPath("$.data.counts.WAITING").value(1))
                .andExpect(jsonPath("$.data.dishes[0].name").value("Avial"));
    }

    @Test
    void theListLeavesTheDishesOut() throws Exception {
        when(runs.latest()).thenReturn(List.of(run()));
        mockMvc.perform(get(BASE + "/runs").with(user(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].total").value(1))
                .andExpect(jsonPath("$.data[0].dishes").doesNotExist());
    }

    @Test
    void retryWorksWithAndWithoutADish() throws Exception {
        when(runs.retry(any(), any())).thenReturn(run());
        mockMvc.perform(post(BASE + "/runs/run/retry").with(user(1L, "ADMIN"))).andExpect(status().isOk());
        verify(runs).retry("run", null);
        mockMvc.perform(post(BASE + "/runs/run/retry").with(user(1L, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"dishId\":\"d1\"}")).andExpect(status().isOk());
        verify(runs).retry("run", "d1");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"requestId\":\"request-1\",\"country\":\" \",\"dishes\":[{\"name\":\"Avial\"}]}",
            "{\"requestId\":\"request-1\",\"country\":\"India\",\"dishes\":[]}",
            "{\"requestId\":\"request-1\",\"country\":\"India\",\"dishes\":[{\"name\":\"\"}]}",
            "{\"requestId\":\"a b\",\"country\":\"India\",\"dishes\":[{\"name\":\"Avial\"}]}"})
    void anIncompleteRequestIsRefused(String body) throws Exception {
        mockMvc.perform(post(BASE + "/runs").with(user(1L, "ADMIN")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(runs);
    }

    @Test
    void whileAnotherRunGoesOn_theAnswerSaysSo() throws Exception {
        when(runs.start(any(), any())).thenThrow(StarterRecipeException.conflict(StarterRecipeRunService.ANOTHER_RUN));
        mockMvc.perform(post(BASE + "/runs").with(user(1L, "ADMIN")).contentType(MediaType.APPLICATION_JSON).content(START))
                .andExpect(status().isConflict());
    }

    private static StarterRecipeRun run() {
        StarterRecipeRun run = new StarterRecipeRun();
        run.setId("run");
        run.setCountry("India");
        run.setStatus(StarterRecipeRun.Status.RUNNING);
        run.setActiveKey(StarterRecipeRun.ACTIVE);
        run.setDishes(List.of(new Dish("d1", "Avial", "Kerala", null)));
        return run;
    }

    private static RequestPostProcessor user(Long userId, String userType) {
        return authentication(new UsernamePasswordAuthenticationToken(
                userId, null, List.of(new SimpleGrantedAuthority("ROLE_" + userType))));
    }
}
