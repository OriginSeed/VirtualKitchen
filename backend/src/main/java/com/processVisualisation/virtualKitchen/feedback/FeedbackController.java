package com.processVisualisation.virtualKitchen.feedback;

import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.logging.LogAction;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.MyFeedback;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.SubmitRequest;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;

/** A signed-in user's feedback: sending a report (bug, idea, complaint...) and seeing their own reports. */
@RestController
@LogAction("feedback")
@RequestMapping("/api/v1/feedback")
public class FeedbackController {

    private final FeedbackService service;

    public FeedbackController(FeedbackService service) {
        this.service = service;
    }

    /**
     * Sends a report: a multipart request with the {@code report} JSON part and an optional {@code screenshot}
     * image part.
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<MyFeedback> create(@Valid @RequestPart("report") SubmitRequest report,
                                          @RequestPart(value = "screenshot", required = false) MultipartFile screenshot) {
        return ok(service.submit(CurrentUser.requireUserId(), report, screenshot), "sent");
    }

    /** The caller's own reports, newest first, with their status and any reply. */
    @GetMapping("/mine")
    public ApiResponse<List<MyFeedback>> mine() {
        return ok(service.mine(CurrentUser.requireUserId()), "fetched");
    }

    private static <T> ApiResponse<T> ok(T data, String message) {
        return ApiResponse.<T>builder().success(true).message(message).data(data).timestamp(LocalDateTime.now()).build();
    }
}
