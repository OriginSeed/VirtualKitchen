package com.processVisualisation.virtualKitchen.common.web;

import com.processVisualisation.virtualKitchen.ai.platform.queue.AiQueueFullException;
import com.processVisualisation.virtualKitchen.ai.platform.registry.AiCapability;
import com.processVisualisation.virtualKitchen.ai.recipe.generation.dto.RecipeProcessGenerationRequestDTO;
import com.processVisualisation.virtualKitchen.ai.recipe.visualization.LegacyVisualsDisabledException;
import com.processVisualisation.virtualKitchen.auth.dto.LoginRequestDTO;
import com.processVisualisation.virtualKitchen.common.logging.MdcKeys;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.NoSuchElementException;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end (standalone MockMvc, no database) checks of how failed requests are answered: validation limits on
 * AI request text, class-level validation errors, unreadable and oversized bodies, and the stable error codes.
 */
class ProductionHardeningWebTest {

    private MockMvc mockMvc;

    @RestController
    static class TestController {
        @PostMapping("/generate")
        String generate(@Valid @RequestBody RecipeProcessGenerationRequestDTO body) {
            return "ok";
        }

        @PostMapping("/class-level")
        String classLevel(@Valid @RequestBody ClassLevelOnly body) {
            return "ok";
        }

        @PostMapping("/echo")
        String echo(@RequestBody String body) {
            return "ok";
        }

        @PostMapping("/missing")
        String missing() {
            throw new NoSuchElementException("recipe 42 not found in collection recipes");
        }

        @PostMapping("/busy")
        String busy() {
            throw new AiQueueFullException(AiCapability.TEXT_TO_TEXT);
        }

        @GetMapping("/recipes/{id}")
        String recipe(@PathVariable Long id) {
            return "ok";
        }

        @GetMapping("/search")
        String search(@RequestParam String q) {
            return "ok";
        }

        @PostMapping("/login")
        String login(@Valid @RequestBody LoginRequestDTO body) {
            return "ok";
        }

        @PostMapping("/legacy-visuals")
        String legacyVisuals() {
            throw new LegacyVisualsDisabledException();
        }
    }

    static class ClassLevelOnly {
        public String a;

        @AssertTrue(message = "Fill in field a")
        public boolean isValid() {
            return a != null;
        }
    }

    @BeforeEach
    void setUp() {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator)
                .addFilters(new RequestSizeLimitFilter(1024))
                .build();
    }

    @Test
    void oversizedRecipeTextIsAFriendly400() throws Exception {
        String text = "a".repeat(InputLimits.RECIPE_TEXT + 1);
        RequestSizeLimitFilter noLimit = new RequestSizeLimitFilter(Long.MAX_VALUE);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new TestController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validatorBean())
                .addFilters(noLimit)
                .build();

        mvc.perform(post("/generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipeText\":\"" + text + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Recipe text can be at most 8000 characters"));
    }

    @Test
    void classLevelValidationErrorIsA400NotA500() throws Exception {
        mockMvc.perform(post("/class-level").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Fill in field a"))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void malformedJsonGetsAFriendlyMessage() throws Exception {
        mockMvc.perform(post("/generate").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.message").value(GlobalExceptionHandler.UNREADABLE_BODY));
    }

    @Test
    void bodyOverTheSizeLimitIs413() throws Exception {
        mockMvc.perform(post("/generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipeText\":\"" + "b".repeat(2000) + "\"}"))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
    }

    @Test
    void notFoundHidesInternalDetail() throws Exception {
        mockMvc.perform(post("/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value(GlobalExceptionHandler.NOT_FOUND));
    }

    @Test
    void fullAiQueueIsCodedAiBusy() throws Exception {
        mockMvc.perform(post("/busy"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AI_BUSY"));
    }

    @Test
    void aNonNumericPathIdIsA400WithTheStandardEnvelope() throws Exception {
        MDC.put(MdcKeys.REQUEST_ID, "req-abc");
        try {
            mockMvc.perform(get("/recipes/abc"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                    .andExpect(jsonPath("$.message").value(GlobalExceptionHandler.INVALID_PARAMETER))
                    .andExpect(jsonPath("$.requestId").value("req-abc"));
        } finally {
            MDC.remove(MdcKeys.REQUEST_ID);
        }
    }

    @Test
    void aMissingRequiredParameterIsA400WithTheStandardEnvelope() throws Exception {
        mockMvc.perform(get("/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.message").value(GlobalExceptionHandler.INVALID_PARAMETER));
    }

    @Test
    void anEmptyLoginBodyReportsEveryMissingField() throws Exception {
        mockMvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Email is required. Password is required."));
    }

    @Test
    void aRetiredEndpointIsCodedGone() throws Exception {
        mockMvc.perform(post("/legacy-visuals"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("GONE"));
    }

    @Test
    void tomcatSwallowsAnOversizedBodySoThe413ReachesTheBrowser() throws Exception {
        // Tomcat closes the connection (a browser "network error", no CORS-readable 413) when the unread rest of a
        // rejected body is over server.tomcat.max-swallow-size, whose default (2 MB) is below our 5 MB limit.
        java.util.Properties properties = new java.util.Properties();
        try (java.io.InputStream in = getClass().getResourceAsStream("/application.properties")) {
            properties.load(in);
        }
        long maxBody = Long.parseLong(properties.getProperty("app.http.max-body-bytes"));
        long swallow = org.springframework.util.unit.DataSize.parse(properties.getProperty("server.tomcat.max-swallow-size")).toBytes();
        org.junit.jupiter.api.Assertions.assertTrue(swallow > 2 * maxBody,
                "max-swallow-size " + swallow + " must exceed the body limit " + maxBody);
    }

    @Test
    void severalValidationMessagesAreJoinedAsSentences() {
        org.junit.jupiter.api.Assertions.assertEquals("A is required. B is wrong!",
                GlobalExceptionHandler.joinMessages(java.util.stream.Stream.of("A is required", "B is wrong!", "A is required")));
        org.junit.jupiter.api.Assertions.assertEquals("Only one",
                GlobalExceptionHandler.joinMessages(java.util.stream.Stream.of("Only one")));
        org.junit.jupiter.api.Assertions.assertEquals(GlobalExceptionHandler.VALIDATION_FALLBACK,
                GlobalExceptionHandler.joinMessages(java.util.stream.Stream.of()));
    }

    private static LocalValidatorFactoryBean validatorBean() {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        return validator;
    }
}
