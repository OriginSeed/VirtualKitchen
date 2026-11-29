package com.processVisualisation.virtualKitchen.common.web;

import com.processVisualisation.virtualKitchen.analytics.event.ProductEventInterceptor;
import com.processVisualisation.virtualKitchen.analytics.event.ProductEventService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registers {@link ActionContextInterceptor} so every controller request is named in the logs, and
 * {@link ProductEventInterceptor} so successful user actions are recorded as product events (with consent).
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final ObjectProvider<ProductEventService> productEvents;

    public WebMvcConfig(ObjectProvider<ProductEventService> productEvents) {
        this.productEvents = productEvents;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new ActionContextInterceptor());
        ProductEventService events = productEvents.getIfAvailable();
        if (events != null) {
            registry.addInterceptor(new ProductEventInterceptor(events));
        }
    }
}
