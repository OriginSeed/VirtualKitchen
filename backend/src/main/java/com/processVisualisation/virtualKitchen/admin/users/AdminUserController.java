package com.processVisualisation.virtualKitchen.admin.users;

import com.processVisualisation.virtualKitchen.auth.security.CurrentUser;
import com.processVisualisation.virtualKitchen.common.web.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * Admin → Users: find a user and see their credits and purchases. ADMIN only: enforced by the {@code /api/v1/admin/**}
 * rule in {@code SecurityConfig} and again here. Credits are granted through
 * {@code POST /api/v1/admin/users/{userId}/ai-credits/grant}.
 */
@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {

    /** Sent as a body, not in the address: it is often an email, and addresses end up in logs. */
    public record SearchRequest(@Size(max = 200, message = "Search with at most 200 characters") String text, int page, int size) {
    }

    private final AdminUserService users;

    public AdminUserController(AdminUserService users) {
        this.users = users;
    }

    @PostMapping("/search")
    public ApiResponse<AdminUserService.UserPage> search(@Valid @RequestBody SearchRequest request) {
        CurrentUser.requireAdmin();
        return ok("Users", users.search(request.text(), request.page(), request.size()));
    }

    @GetMapping("/{userId}")
    public ApiResponse<AdminUserService.UserDetails> details(@PathVariable Long userId) {
        CurrentUser.requireAdmin();
        return ok("User", users.details(userId));
    }

    private static <T> ApiResponse<T> ok(String message, T data) {
        return ApiResponse.<T>builder().success(true).message(message).data(data).timestamp(LocalDateTime.now()).build();
    }
}
