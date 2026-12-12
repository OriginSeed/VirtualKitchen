package com.processVisualisation.virtualKitchen.analytics.posthog;

import com.processVisualisation.virtualKitchen.analytics.event.ProductEvent;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class PostHogForwarderTest {

    private static final String HOST = "https://posthog.example.test";

    static final class InlineExecutor extends AbstractExecutorService {
        @Override public void execute(Runnable command) { command.run(); }
        @Override public void shutdown() { }
        @Override public List<Runnable> shutdownNow() { return List.of(); }
        @Override public boolean isShutdown() { return false; }
        @Override public boolean isTerminated() { return false; }
        @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }
    }

    private final RestClient.Builder builder = RestClient.builder().baseUrl(HOST);
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    private PostHogForwarder forwarder(String projectId, String personalKey) {
        return new PostHogForwarder(builder.build(), "phc_test", projectId, personalKey, new InlineExecutor());
    }

    private static ProductEvent event() {
        ProductEvent e = new ProductEvent();
        e.setUserId(7L);
        e.setName("cook_mode.started");
        e.setProps(Map.of("recipeId", "42"));
        e.setSource("web");
        e.setSessionId("0190f3a4-aaaa-7bbb-8ccc-123456789abc");
        e.setDevice("mobile");
        e.setCountry("IN");
        e.setTs(Instant.parse("2026-12-12T10:00:00Z"));
        return e;
    }

    @Test
    void sendsTheStoredEventWithGeolocationOff() {
        server.expect(requestTo(HOST + "/capture/"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.api_key").value("phc_test"))
                .andExpect(jsonPath("$.event").value("cook_mode.started"))
                .andExpect(jsonPath("$.distinct_id").value("7"))
                .andExpect(jsonPath("$.timestamp").value("2026-12-12T10:00:00Z"))
                .andExpect(jsonPath("$.properties.recipeId").value("42"))
                .andExpect(jsonPath("$.properties.device").value("mobile"))
                .andExpect(jsonPath("$.properties.$session_id").value("0190f3a4-aaaa-7bbb-8ccc-123456789abc"))
                .andExpect(jsonPath("$.properties.$geoip_disable").value(true))
                .andExpect(jsonPath("$.properties.$ip").doesNotExist())
                .andRespond(withSuccess());

        forwarder(null, null).forward(event());
        server.verify();
    }

    @Test
    void aFailedCaptureIsSwallowedAndCounted() {
        server.expect(requestTo(HOST + "/capture/")).andRespond(withServerError());
        PostHogForwarder forwarder = forwarder(null, null);
        assertThatCode(() -> forwarder.forward(event())).doesNotThrowAnyException();
        assertThat(forwarder.droppedCount()).isEqualTo(1);
    }

    @Test
    void withoutHostOrKeyNothingIsSent() {
        PostHogForwarder noHost = new PostHogForwarder(null, "phc_test", null, null, new InlineExecutor());
        PostHogForwarder noKey = new PostHogForwarder(builder.build(), "", null, null, new InlineExecutor());
        noHost.forward(event());
        noKey.forward(event());
        noKey.deletePerson(7L);
        assertThat(noHost.enabled()).isFalse();
        assertThat(noKey.enabled()).isFalse();
        server.verify();
    }

    @Test
    void erasureFindsThePersonByUserIdAndDeletesItWithEvents() {
        server.expect(requestTo(HOST + "/api/projects/12/persons/?distinct_id=7"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer phx_secret"))
                .andRespond(withSuccess("{\"results\":[{\"id\":\"uuid-1\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(HOST + "/api/projects/12/persons/uuid-1/?delete_events=true"))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(header("Authorization", "Bearer phx_secret"))
                .andRespond(withSuccess());

        forwarder("12", "phx_secret").deletePerson(7L);
        server.verify();
    }

    @Test
    void erasureWithoutAdminKeyOnlyLogs() {
        assertThatCode(() -> forwarder(null, null).deletePerson(7L)).doesNotThrowAnyException();
        server.verify();
    }
}
