package com.processVisualisation.virtualKitchen.feedback;

import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.logging.LogAction;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.AdminFeedback;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.AdminPage;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.AdminUpdate;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/** The admin feedback inbox ({@code /api/v1/admin/**} is ADMIN-only in {@code SecurityConfig}). */
@RestController
@LogAction("adminFeedback")
@RequestMapping("/api/v1/admin/feedback")
public class AdminFeedbackController {

    private final FeedbackService service;

    public AdminFeedbackController(FeedbackService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<AdminPage> list(@RequestParam(required = false) List<FeedbackType> type,
                                       @RequestParam(required = false) List<FeedbackStatus> status,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "25") int size) {
        return ok(service.list(type, status, page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<AdminFeedback> get(@PathVariable String id) {
        return ok(service.get(id));
    }

    @PatchMapping("/{id}")
    public ApiResponse<AdminFeedback> update(@PathVariable String id, @Valid @RequestBody AdminUpdate update) {
        return ok(service.update(id, update, CurrentUser.requireUserId()));
    }

    /** The report's screenshot, sent as the image itself (never cached: it may show personal data). */
    @GetMapping("/{id}/screenshot")
    public ResponseEntity<byte[]> screenshot(@PathVariable String id) {
        FeedbackService.Screenshot screenshot = service.screenshot(id);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(screenshot.contentType()))
                .body(screenshot.bytes());
    }

    private static <T> ApiResponse<T> ok(T data) {
        return ApiResponse.<T>builder().success(true).message("ok").data(data).timestamp(LocalDateTime.now()).build();
    }
}
