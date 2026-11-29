package com.processVisualisation.virtualKitchen.analytics.event;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Untrusted input from the browser and request headers is cut down before it is stored. */
class ProductEventInputTest {

    @Test
    void propsKeepOnlyShortScalarsWithSafeKeys() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("step", 3);
        props.put("done", true);
        props.put("path", "x".repeat(500));
        props.put("bad key!", "dropped");
        props.put("nested", Map.of("a", 1));
        props.put("list", List.of(1, 2));

        Map<String, Object> clean = ProductEventController.sanitize(props);

        assertThat(clean).containsOnlyKeys("step", "done", "path");
        assertThat((String) clean.get("path")).hasSize(ProductEventController.MAX_STRING);
    }

    @Test
    void propsAreCappedInNumber() {
        Map<String, Object> props = new LinkedHashMap<>();
        for (int i = 0; i < 30; i++) {
            props.put("k" + (char) ('a' + i % 26) + i / 26, i);
        }
        assertThat(ProductEventController.sanitize(props)).hasSize(ProductEventController.MAX_PROPS);
    }

    @Test
    void browserTimeFarFromServerTimeIsReplaced() {
        Instant now = Instant.parse("2026-11-29T10:00:00Z");
        Instant close = now.minus(Duration.ofMinutes(5));
        assertThat(ProductEventController.clampTs(close, now)).isEqualTo(close);
        assertThat(ProductEventController.clampTs(now.minus(Duration.ofDays(3)), now)).isEqualTo(now);
        assertThat(ProductEventController.clampTs(null, now)).isEqualTo(now);
    }

    @Test
    void clientInfoIsCoarse() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36");
        request.addHeader("Accept-Language", "hi-IN,hi;q=0.9,en;q=0.8");
        request.addHeader("CF-IPCountry", "in");

        ClientInfo info = ClientInfo.from(request);

        assertThat(info).isEqualTo(new ClientInfo("mobile", "android", "chrome", "hi", "IN"));
    }

    @Test
    void desktopBrowsersAreTellApart() {
        assertThat(ClientInfo.browser("Mozilla/5.0 (Windows NT 10.0) AppleWebKit Chrome/120 Safari/537 Edg/120")).isEqualTo("edge");
        assertThat(ClientInfo.browser("Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0) AppleWebKit Version/17 Safari/605")).isEqualTo("safari");
        assertThat(ClientInfo.os("Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0)")).isEqualTo("macos");
        assertThat(ClientInfo.device("Mozilla/5.0 (iPad; CPU OS 17_0 like Mac OS X)")).isEqualTo("tablet");
    }

    @Test
    void unknownCountryMarkerIsIgnored() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("CF-IPCountry", "XX");
        assertThat(ClientInfo.from(request).country()).isNull();
    }
}
