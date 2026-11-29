package com.processVisualisation.virtualKitchen.feedback;

import com.processVisualisation.virtualKitchen.auth.security.JwtService;
import com.processVisualisation.virtualKitchen.auth.security.SecurityConfig;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.AdminPage;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.MyFeedback;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.SubmitRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Feedback is for signed-in users (as themselves); the inbox is for admins only. */
@WebMvcTest({FeedbackController.class, AdminFeedbackController.class})
@Import(SecurityConfig.class)
class FeedbackControllersTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private FeedbackService service;
    @MockitoBean
    private JwtService jwtService;

    private static final MockMultipartFile REPORT = new MockMultipartFile("report", "", MediaType.APPLICATION_JSON_VALUE,
            "{\"type\":\"BUG\",\"title\":\"Broken\",\"description\":\"It broke\",\"context\":{\"page\":\"/kitchen\"}}".getBytes());

    private static MyFeedback mine() {
        return new MyFeedback("f1", FeedbackType.BUG, "Broken", "It broke", FeedbackStatus.NEW, null, false,
                LocalDateTime.now(), LocalDateTime.now());
    }

    @Test
    void signedOutCantSendOrReadFeedback() throws Exception {
        mockMvc.perform(multipart("/api/v1/feedback").file(REPORT)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/feedback/mine")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void aReportIsSentAsTheSignedInUser() throws Exception {
        when(service.submit(eq(7L), any(), isNull())).thenReturn(mine());

        mockMvc.perform(multipart("/api/v1/feedback").file(REPORT).param("userId", "99").with(user(7L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("f1"));

        ArgumentCaptor<SubmitRequest> request = ArgumentCaptor.forClass(SubmitRequest.class);
        verify(service).submit(eq(7L), request.capture(), isNull());
        assertThat(request.getValue().context()).containsEntry("page", "/kitchen");
    }

    @Test
    void aScreenshotPartIsPassedOn() throws Exception {
        MockMultipartFile shot = new MockMultipartFile("screenshot", "s.png", "image/png", new byte[]{1, 2, 3});
        when(service.submit(eq(7L), any(), any())).thenReturn(mine());

        mockMvc.perform(multipart("/api/v1/feedback").file(REPORT).file(shot).with(user(7L))).andExpect(status().isOk());
        verify(service).submit(eq(7L), any(), any());
    }

    @Test
    void aReportNeedsATypeTitleAndDescription() throws Exception {
        MockMultipartFile empty = new MockMultipartFile("report", "", MediaType.APPLICATION_JSON_VALUE,
                "{\"type\":\"BUG\",\"title\":\" \",\"description\":\"x\"}".getBytes());

        mockMvc.perform(multipart("/api/v1/feedback").file(empty).with(user(7L)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Add a short title."));
        verifyNoInteractions(service);
    }

    @Test
    void usersListOnlyTheirOwnReports() throws Exception {
        when(service.mine(7L)).thenReturn(List.of(mine()));

        mockMvc.perform(get("/api/v1/feedback/mine").with(user(7L))).andExpect(status().isOk());
        verify(service).mine(7L);
    }

    @Test
    void theInboxIsForAdminsOnly() throws Exception {
        mockMvc.perform(get("/api/v1/admin/feedback").with(user(7L))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/feedback/f1/screenshot").with(user(7L))).andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/admin/feedback/f1").with(user(7L)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"RESOLVED\"}")).andExpect(status().isForbidden());
        verifyNoInteractions(service);

        when(service.list(any(), any(), anyInt(), anyInt())).thenReturn(new AdminPage(List.of(), 0, 0, 25));
        mockMvc.perform(get("/api/v1/admin/feedback").param("status", "NEW").with(admin(1L))).andExpect(status().isOk());
        verify(service).list(isNull(), eq(List.of(FeedbackStatus.NEW)), eq(0), eq(25));
    }

    @Test
    void adminsSeeScreenshotsAsUncachedImages() throws Exception {
        when(service.screenshot("f1")).thenReturn(new FeedbackService.Screenshot(new byte[]{1}, "image/png"));

        mockMvc.perform(get("/api/v1/admin/feedback/f1/screenshot").with(admin(1L)))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    assertThat(result.getResponse().getContentType()).isEqualTo("image/png");
                    assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store");
                });
    }

    private static RequestPostProcessor user(Long userId) {
        return authentication(new UsernamePasswordAuthenticationToken(userId, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private static RequestPostProcessor admin(Long userId) {
        return authentication(new UsernamePasswordAuthenticationToken(userId, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }
}
