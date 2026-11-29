package com.processVisualisation.virtualKitchen.analytics.event;

import com.processVisualisation.virtualKitchen.common.web.ActionContextInterceptor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Records a server product event when a request mapped in {@link EventNames#SERVER_ROUTES} succeeds (2xx), so
 * controllers need no tracking code. Props are the whitelisted id path variables only.
 */
public class ProductEventInterceptor implements HandlerInterceptor {

    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9:_.-]{1,80}$");

    private final ProductEventService events;
    private final Map<Method, Optional<String>> eventByHandler = new ConcurrentHashMap<>();

    public ProductEventInterceptor(ProductEventService events) {
        this.events = events;
    }

    @Override
    public void afterCompletion(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                @NonNull Object handler, @Nullable Exception ex) {
        if (ex != null || response.getStatus() < 200 || response.getStatus() >= 300
                || !(handler instanceof HandlerMethod handlerMethod)) {
            return;
        }
        Optional<String> eventName = eventByHandler.computeIfAbsent(handlerMethod.getMethod(),
                m -> Optional.ofNullable(EventNames.SERVER_ROUTES.get(
                        ActionContextInterceptor.describe(handlerMethod).action())));
        if (eventName.isEmpty()) {
            return;
        }
        Long userId = currentUserId();
        if (userId == null) {
            return;
        }
        events.track(userId, eventName.get(), idProps(request), ClientInfo.from(request));
    }

    private static Long currentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof Long id ? id : null;
    }

    static Map<String, Object> idProps(HttpServletRequest request) {
        if (!(request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> vars)) {
            return Map.of();
        }
        Map<String, Object> props = new LinkedHashMap<>();
        for (String key : EventNames.ID_PATH_VARIABLES) {
            if (vars.get(key) instanceof String value && SAFE_ID.matcher(value).matches()) {
                // "id" on RecipeTemplateController is a recipe id; name it so funnels can join on it.
                props.put("id".equals(key) ? "recipeId" : key, value);
            }
        }
        return props;
    }
}
