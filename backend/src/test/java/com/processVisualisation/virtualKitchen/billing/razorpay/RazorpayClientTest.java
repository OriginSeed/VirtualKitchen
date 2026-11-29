package com.processVisualisation.virtualKitchen.billing.razorpay;

import com.processVisualisation.virtualKitchen.billing.BillingException;
import com.processVisualisation.virtualKitchen.billing.BillingProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Against a mocked Razorpay API, never the real one. */
class RazorpayClientTest {

    private MockRestServiceServer server;
    private RazorpayClient client;
    private BillingProperties properties;

    @BeforeEach
    void setUp() {
        properties = new BillingProperties();
        properties.getRazorpay().setKeyId("rzp_test_sentinel");
        properties.getRazorpay().setKeySecret("sentinel-secret");
        RestClient.Builder builder = RestClient.builder().baseUrl("https://razorpay.example");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new RazorpayClient(builder.build(), properties);
    }

    @Test
    void createsAnOrderWithBasicAuthAndTheServerAmount() {
        String auth = "Basic " + Base64.getEncoder()
                .encodeToString("rzp_test_sentinel:sentinel-secret".getBytes(StandardCharsets.UTF_8));
        server.expect(requestTo("https://razorpay.example/v1/orders"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", auth))
                .andExpect(content().json("{\"amount\":44900,\"currency\":\"INR\",\"receipt\":\"p1\","
                        + "\"notes\":{\"purchase_id\":\"p1\"}}"))
                .andRespond(withSuccess("{\"id\":\"order_123\",\"amount\":44900}", MediaType.APPLICATION_JSON));

        assertThat(client.createOrder(44900, "INR", "p1", Map.of("purchase_id", "p1"))).isEqualTo("order_123");
        server.verify();
    }

    @Test
    void readsAPayment() {
        server.expect(requestTo("https://razorpay.example/v1/payments/pay_1"))
                .andRespond(withSuccess("{\"id\":\"pay_1\",\"order_id\":\"order_123\",\"status\":\"captured\","
                        + "\"amount\":44900,\"currency\":\"INR\"}", MediaType.APPLICATION_JSON));

        RazorpayPayment payment = client.fetchPayment("pay_1");

        assertThat(payment).isEqualTo(new RazorpayPayment("pay_1", "order_123", "captured", 44900, "INR"));
        assertThat(payment.isCaptured()).isTrue();
    }

    @Test
    void listsAnOrdersPayments() {
        server.expect(requestTo("https://razorpay.example/v1/orders/order_123/payments"))
                .andRespond(withSuccess("{\"items\":[{\"id\":\"pay_1\",\"status\":\"failed\"},"
                        + "{\"id\":\"pay_2\",\"order_id\":\"order_123\",\"status\":\"captured\",\"amount\":100,"
                        + "\"currency\":\"INR\"}]}", MediaType.APPLICATION_JSON));

        List<RazorpayPayment> payments = client.fetchOrderPayments("order_123");

        assertThat(payments).extracting(RazorpayPayment::id).containsExactly("pay_1", "pay_2");
    }

    @Test
    void aGatewayErrorBecomesPaymentUnavailableWithoutItsDetail() {
        server.expect(requestTo("https://razorpay.example/v1/payments/pay_1"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("{\"error\":{\"description\":\"bad key\"}}"));

        assertThatThrownBy(() -> client.fetchPayment("pay_1"))
                .isInstanceOf(BillingException.class)
                .satisfies(e -> assertThat(((BillingException) e).getClientMessage()).doesNotContain("bad key"));
    }

    @Test
    void refusesToCallWithoutKeys() {
        properties.getRazorpay().setKeySecret("");
        assertThatThrownBy(() -> client.fetchPayment("pay_1")).isInstanceOf(BillingException.class);
    }
}
