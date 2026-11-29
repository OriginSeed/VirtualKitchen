package com.processVisualisation.virtualKitchen.analytics.event;

import com.processVisualisation.virtualKitchen.common.web.ActionContextInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Guards {@link EventNames#SERVER_ROUTES} against controller renames silently switching tracking off. */
class ProductEventRoutesTest {

    @Test
    void everyMappedActionStillMatchesAHandler() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        Set<String> actions = new HashSet<>();
        for (BeanDefinition bd : scanner.findCandidateComponents("com.processVisualisation.virtualKitchen")) {
            Class<?> type = Class.forName(bd.getBeanClassName());
            for (Method m : type.getDeclaredMethods()) {
                if (AnnotatedElementUtils.hasAnnotation(m, RequestMapping.class)) {
                    actions.add(ActionContextInterceptor.describe(type, m).action());
                }
            }
        }
        assertThat(actions).containsAll(EventNames.SERVER_ROUTES.keySet());
    }

    @Test
    void eventNamesAreObjectDotAction() {
        EventNames.SERVER_ROUTES.values().forEach(n -> assertThat(n).matches("^[a-z_]+\\.[a-z_]+$"));
        EventNames.WEB_EVENTS.forEach(n -> assertThat(n).matches("^[a-z_]+\\.[a-z_]+$"));
    }
}
