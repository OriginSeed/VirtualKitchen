package com.processVisualisation.virtualKitchen.analytics.event;

import com.processVisualisation.virtualKitchen.analytics.consent.ConsentService;
import com.processVisualisation.virtualKitchen.analytics.posthog.PostHogForwarder;
import com.processVisualisation.virtualKitchen.auth.model.User;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductEventServiceTest {

    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final ConsentService consent = mock(ConsentService.class);
    private final PostHogForwarder posthog = mock(PostHogForwarder.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneOffset.UTC);
    private final ClientInfo client = new ClientInfo("mobile", "android", "chrome", "en", "IN");

    /** Runs tasks on the calling thread so the test can check the write. */
    static final class InlineExecutor extends AbstractExecutorService {
        private boolean shutdown;
        @Override public void execute(Runnable command) { command.run(); }
        @Override public void shutdown() { shutdown = true; }
        @Override public List<Runnable> shutdownNow() { shutdown = true; return List.of(); }
        @Override public boolean isShutdown() { return shutdown; }
        @Override public boolean isTerminated() { return shutdown; }
        @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }
    }

    private ProductEventService service(boolean enabled) {
        return new ProductEventService(mongo, consent, posthog, new InlineExecutor(), clock, enabled);
    }

    @Test
    void withoutConsentNothingIsStored() {
        when(consent.analyticsAllowed(7L)).thenReturn(false);
        service(true).track(7L, "recipe.created", Map.of("recipeId", "1"), client);
        verify(mongo, never()).insert(any(ProductEvent.class));
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(User.class));
        verify(posthog, never()).forward(any());
    }

    @Test
    void withConsentTheEventIsStoredWithCoarseClientInfo() {
        when(consent.analyticsAllowed(7L)).thenReturn(true);
        service(true).track(7L, "recipe.created", Map.of("recipeId", "1"), client);

        ArgumentCaptor<ProductEvent> captor = ArgumentCaptor.forClass(ProductEvent.class);
        verify(mongo).insert(captor.capture());
        ProductEvent e = captor.getValue();
        assertThat(e.getUserId()).isEqualTo(7L);
        assertThat(e.getName()).isEqualTo("recipe.created");
        assertThat(e.getProps()).containsEntry("recipeId", "1");
        assertThat(e.getSource()).isEqualTo("server");
        assertThat(e.getDevice()).isEqualTo("mobile");
        assertThat(e.getCountry()).isEqualTo("IN");
        assertThat(e.getTs()).isEqualTo(clock.instant());
        verify(posthog).forward(e);
    }

    @Test
    void aFailedWriteIsNotForwarded() {
        when(consent.analyticsAllowed(7L)).thenReturn(true);
        when(mongo.insert(any(ProductEvent.class))).thenThrow(new RuntimeException("db down"));
        service(true).track(7L, "recipe.viewed", Map.of(), client);
        verify(posthog, never()).forward(any());
    }

    @Test
    void erasureAlsoDeletesThePostHogPerson() {
        when(mongo.remove(any(Query.class), eq(ProductEvent.class)))
                .thenReturn(com.mongodb.client.result.DeleteResult.acknowledged(3));
        assertThat(service(true).deleteForUser(7L)).isEqualTo(3);
        verify(posthog).deletePerson(7L);
    }

    @Test
    void lastActiveIsWrittenAtMostOncePerHour() {
        when(consent.analyticsAllowed(7L)).thenReturn(true);
        ProductEventService service = service(true);
        service.track(7L, "recipe.viewed", Map.of(), client);
        service.track(7L, "recipe.viewed", Map.of(), client);
        verify(mongo, times(2)).insert(any(ProductEvent.class));
        verify(mongo, times(1)).updateFirst(any(Query.class), any(Update.class), eq(User.class));
    }

    @Test
    void aFailedWriteIsSwallowedAndCounted() {
        when(consent.analyticsAllowed(7L)).thenReturn(true);
        when(mongo.insert(any(ProductEvent.class))).thenThrow(new RuntimeException("db down"));
        ProductEventService service = service(true);
        assertThatCode(() -> service.track(7L, "recipe.viewed", Map.of(), client)).doesNotThrowAnyException();
        assertThat(service.droppedCount()).isEqualTo(1);
    }

    @Test
    void disabledServiceDoesNothing() {
        service(false).track(7L, "recipe.viewed", Map.of(), client);
        verify(consent, never()).analyticsAllowed(any());
        verify(mongo, never()).insert(any(ProductEvent.class));
    }
}
