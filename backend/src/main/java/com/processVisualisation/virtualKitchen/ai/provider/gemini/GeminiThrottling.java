package com.processVisualisation.virtualKitchen.ai.provider.gemini;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.processVisualisation.virtualKitchen.ai.provider.exception.AiCommunicationException;
import com.processVisualisation.virtualKitchen.ai.provider.exception.AiRateLimitedException;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads Gemini's "too many requests" (429) and "overloaded" (503) answers, for all its clients. */
final class GeminiThrottling {

    private static final Pattern SECONDS = Pattern.compile("(\\d+(?:\\.\\d+)?)s");

    private GeminiThrottling() {
    }

    static boolean isThrottled(int status) {
        return status == 429 || status == 503;
    }

    /**
     * A retryable {@link AiRateLimitedException} carrying Gemini's requested wait (the {@code Retry-After} header, else
     * the body's {@code RetryInfo.retryDelay}). A 429 caused by a per-day quota stays a plain
     * {@link AiCommunicationException}: waiting seconds won't help.
     *
     * @param client how the message names the client, such as "Gemini TTS"
     */
    static AiCommunicationException toException(String client, RestClientResponseException ex, ObjectMapper objectMapper) {
        int status = ex.getStatusCode().value();
        JsonNode error = readError(ex.getResponseBodyAsString(), objectMapper);
        if (status == 429 && error.toString().contains("PerDay")) {
            return new AiCommunicationException(client + " daily quota exhausted (429)", ex);
        }
        Duration retryAfter = retryAfterHeader(ex);
        if (retryAfter == null) {
            for (JsonNode detail : error.path("details")) {
                retryAfter = parseSeconds(detail.path("retryDelay").asText(""));
                if (retryAfter != null) {
                    break;
                }
            }
        }
        String reason = status == 429 ? "rate limit or quota exceeded (429)" : "model overloaded (503)";
        return new AiRateLimitedException(client + " " + reason, retryAfter, ex);
    }

    private static JsonNode readError(String body, ObjectMapper objectMapper) {
        if (!StringUtils.hasText(body)) {
            return objectMapper.missingNode();
        }
        try {
            return objectMapper.readTree(body).path("error");
        } catch (JsonProcessingException ignored) {
            return objectMapper.missingNode();
        }
    }

    private static Duration retryAfterHeader(RestClientResponseException ex) {
        HttpHeaders headers = ex.getResponseHeaders();
        String value = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
        return value == null ? null : parseSeconds(value.trim() + "s");
    }

    /** Parses Google's duration form ({@code "37s"}, {@code "1.5s"}); null when absent or malformed. */
    private static Duration parseSeconds(String value) {
        Matcher matcher = SECONDS.matcher(value == null ? "" : value.trim());
        if (!matcher.matches()) {
            return null;
        }
        return Duration.ofMillis(Math.round(Double.parseDouble(matcher.group(1)) * 1000));
    }
}
