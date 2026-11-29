package com.processVisualisation.virtualKitchen.billing;

import com.processVisualisation.virtualKitchen.billing.razorpay.RazorpayClient;
import com.processVisualisation.virtualKitchen.billing.razorpay.RazorpayPayment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RazorpayWebhookServiceTest {

    private static final String SECRET = "sentinel-webhook-secret";

    private CreditPurchaseService purchases;
    private RazorpayWebhookEventRepository events;
    private RazorpayWebhookService service;
    private CreditPurchase purchase;

    @BeforeEach
    void setUp() {
        purchases = mock(CreditPurchaseService.class);
        events = mock(RazorpayWebhookEventRepository.class);
        BillingProperties properties = new BillingProperties();
        properties.getRazorpay().setWebhookSecret(SECRET);
        service = new RazorpayWebhookService(purchases, events, properties, mock(RazorpayClient.class));

        purchase = new CreditPurchase();
        purchase.setId("p1");
        purchase.setStatus(CreditPurchaseStatus.CREDITED);
        when(purchases.findByOrderId("order_1")).thenReturn(Optional.of(purchase));
        when(purchases.findByPaymentId("pay_1")).thenReturn(Optional.of(purchase));
        when(purchases.findByOrderId(null)).thenReturn(Optional.empty());
        when(purchases.fulfil(any(), any())).thenReturn(purchase);
    }

    @Test
    void aCapturedPaymentFulfilsTheOrdersPurchase() {
        String body = captured();

        assertThat(service.handle(body, sign(body), "evt_1")).isEqualTo(RazorpayWebhookService.Result.PROCESSED);

        verify(purchases).fulfil(eq(purchase), eq(new RazorpayPayment("pay_1", "order_1", "captured", 44900, "INR")));
        verify(events).save(any());
    }

    @Test
    void aBadSignatureIsRejectedAndNothingRuns() {
        String body = captured();

        assertThat(service.handle(body, sign(body + "x"), "evt_1")).isEqualTo(RazorpayWebhookService.Result.REJECTED);
        assertThat(service.handle(body, null, "evt_1")).isEqualTo(RazorpayWebhookService.Result.REJECTED);

        verify(purchases, never()).fulfil(any(), any());
        verify(events, never()).save(any());
    }

    @Test
    void aRedeliveredEventIsAcknowledgedWithoutProcessing() {
        String body = captured();
        when(events.existsById("evt_1")).thenReturn(true);

        assertThat(service.handle(body, sign(body), "evt_1")).isEqualTo(RazorpayWebhookService.Result.DUPLICATE);
        verify(purchases, never()).fulfil(any(), any());
    }

    @Test
    void aRefundTakesBackCreditsKeyedByRefundId() {
        String body = "{\"event\":\"refund.processed\",\"payload\":{\"refund\":{\"entity\":{\"id\":\"rfnd_9\","
                + "\"payment_id\":\"pay_1\",\"amount\":10000}}}}";

        service.handle(body, sign(body), "evt_2");

        verify(purchases).reverse(purchase, "refund:rfnd_9", 10000, false);
    }

    @Test
    void disputesTakeBackAndGiveBack() {
        String created = "{\"event\":\"payment.dispute.created\",\"payload\":{\"dispute\":{\"entity\":{\"id\":\"disp_1\","
                + "\"payment_id\":\"pay_1\",\"amount\":44900}}}}";
        String won = created.replace("payment.dispute.created", "payment.dispute.won");

        service.handle(created, sign(created), "evt_3");
        service.handle(won, sign(won), "evt_4");

        verify(purchases).reverse(purchase, "dispute:disp_1", 44900, true);
        verify(purchases).reinstateDispute(purchase, "disp_1", 44900);
    }

    @Test
    void eventsForOtherOrdersAndUnusedEventsAreIgnored() {
        String otherOrder = captured().replace("order_1", "order_unknown");
        String unused = "{\"event\":\"invoice.paid\",\"payload\":{}}";
        when(purchases.findByOrderId("order_unknown")).thenReturn(Optional.empty());

        assertThat(service.handle(otherOrder, sign(otherOrder), null)).isEqualTo(RazorpayWebhookService.Result.PROCESSED);
        assertThat(service.handle(unused, sign(unused), null)).isEqualTo(RazorpayWebhookService.Result.IGNORED);
        verify(purchases, never()).fulfil(any(), any());
        verify(purchases, never()).reverse(any(), anyString(), anyLong(), anyBoolean());
    }

    @Test
    void withoutAWebhookSecretEverythingIsRejected() {
        BillingProperties unconfigured = new BillingProperties();
        RazorpayWebhookService noSecret = new RazorpayWebhookService(purchases, events, unconfigured,
                mock(RazorpayClient.class));
        String body = captured();

        assertThat(noSecret.handle(body, sign(body), "evt_1")).isEqualTo(RazorpayWebhookService.Result.REJECTED);
    }

    private static String captured() {
        return "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_1\","
                + "\"order_id\":\"order_1\",\"status\":\"captured\",\"amount\":44900,\"currency\":\"INR\"}}}}";
    }

    private static String sign(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SECRET.getBytes(), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(body.getBytes()));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
