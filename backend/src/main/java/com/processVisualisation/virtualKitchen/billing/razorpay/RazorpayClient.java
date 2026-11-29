package com.processVisualisation.virtualKitchen.billing.razorpay;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.processVisualisation.virtualKitchen.billing.BillingException;
import com.processVisualisation.virtualKitchen.billing.BillingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The few Razorpay REST calls this app makes, over Spring's {@link RestClient} with HTTP Basic auth
 * ({@code key_id:key_secret}). No Razorpay SDK. Every failure becomes {@link BillingException#gatewayUnavailable};
 * Razorpay's error text is logged (it never contains the secret) and never sent to the browser.
 */
@Component
public class RazorpayClient {

    private static final Logger log = LoggerFactory.getLogger(RazorpayClient.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient restClient;
    private final BillingProperties.Razorpay properties;

    @Autowired
    public RazorpayClient(BillingProperties billingProperties) {
        this(defaultRestClient(billingProperties.getRazorpay()), billingProperties);
    }

    /** For tests: a client bound to a mock server. */
    public RazorpayClient(RestClient restClient, BillingProperties billingProperties) {
        this.restClient = restClient;
        this.properties = billingProperties.getRazorpay();
    }

    private static RestClient defaultRestClient(BillingProperties.Razorpay properties) {
        int timeout = Math.toIntExact(Math.max(1_000L, properties.getTimeoutMs()));
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(timeout));
        requestFactory.setReadTimeout(Duration.ofMillis(timeout));
        return RestClient.builder().baseUrl(properties.getBaseUrl()).requestFactory(requestFactory).build();
    }

    /**
     * Creates an order (POST /v1/orders). Razorpay's order is what binds the amount: checkout can only pay exactly
     * this amount, and the signature the browser returns is tied to this order id.
     *
     * @param receipt our purchase id (max 40 chars), shown in the Razorpay dashboard
     * @param notes   up to 15 short key/value pairs stored on the order
     * @return the Razorpay order id
     */
    public String createOrder(long amountPaise, String currency, String receipt, Map<String, String> notes) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("amount", amountPaise);
        body.put("currency", currency);
        body.put("receipt", receipt);
        body.put("notes", notes);
        JsonNode order = call("create_order", () -> restClient.post()
                .uri("/v1/orders")
                .header(HttpHeaders.AUTHORIZATION, basicAuth())
                .contentType(MediaType.APPLICATION_JSON)
                .body(toJson(body))
                .retrieve()
                .body(String.class));
        String orderId = order.path("id").asText(null);
        if (orderId == null || orderId.isBlank()) {
            throw BillingException.gatewayUnavailable(new IllegalStateException("Razorpay order response had no id"));
        }
        return orderId;
    }

    /** GET /v1/payments/{id}. */
    public RazorpayPayment fetchPayment(String paymentId) {
        JsonNode payment = call("fetch_payment", () -> restClient.get()
                .uri("/v1/payments/{id}", paymentId)
                .header(HttpHeaders.AUTHORIZATION, basicAuth())
                .retrieve()
                .body(String.class));
        return toPayment(payment);
    }

    /** GET /v1/orders/{id}/payments: every payment attempt made against the order. */
    public List<RazorpayPayment> fetchOrderPayments(String orderId) {
        JsonNode response = call("fetch_order_payments", () -> restClient.get()
                .uri("/v1/orders/{id}/payments", orderId)
                .header(HttpHeaders.AUTHORIZATION, basicAuth())
                .retrieve()
                .body(String.class));
        List<RazorpayPayment> payments = new ArrayList<>();
        for (JsonNode item : response.path("items")) {
            payments.add(toPayment(item));
        }
        return payments;
    }

    /** Reads a payment entity, from an API response or a webhook payload alike. */
    public static RazorpayPayment toPayment(JsonNode node) {
        return new RazorpayPayment(
                node.path("id").asText(null),
                node.path("order_id").asText(null),
                node.path("status").asText(null),
                node.path("amount").asLong(-1),
                node.path("currency").asText(null));
    }

    private JsonNode call(String operation, java.util.function.Supplier<String> request) {
        if (!properties.isConfigured()) {
            throw BillingException.disabled();
        }
        try {
            String body = request.get();
            return JSON.readTree(body == null ? "{}" : body);
        } catch (RestClientResponseException e) {
            log.error("event=razorpay_call_failed operation={} status={} error=\"{}\"", operation,
                    e.getStatusCode().value(), oneLine(e.getResponseBodyAsString()));
            throw BillingException.gatewayUnavailable(e);
        } catch (RestClientException | JsonProcessingException e) {
            log.error("event=razorpay_call_failed operation={} errorType={}", operation, e.getClass().getSimpleName());
            throw BillingException.gatewayUnavailable(e);
        }
    }

    private String basicAuth() {
        String credentials = properties.getKeyId() + ":" + properties.getKeySecret();
        return "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
    }

    private static String toJson(Object body) {
        try {
            return JSON.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String oneLine(String text) {
        if (text == null) {
            return "";
        }
        String flat = text.replaceAll("\\s+", " ");
        return flat.length() > 300 ? flat.substring(0, 300) : flat;
    }
}
