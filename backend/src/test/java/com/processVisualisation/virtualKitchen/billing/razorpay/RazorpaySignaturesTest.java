package com.processVisualisation.virtualKitchen.billing.razorpay;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RazorpaySignaturesTest {

    private static final String SECRET = "test-secret-not-real";

    @Test
    void hmacMatchesAKnownVector() {
        // RFC 4231 test case 2: key "Jefe", data "what do ya want for nothing?".
        assertThat(RazorpaySignatures.hmacHex("what do ya want for nothing?", "Jefe"))
                .isEqualTo("5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843");
    }

    @Test
    void acceptsRazorpaysCheckoutSignature() {
        String signature = RazorpaySignatures.hmacHex("order_A|pay_B", SECRET);
        assertThat(RazorpaySignatures.verifyPayment("order_A", "pay_B", signature, SECRET)).isTrue();
        assertThat(RazorpaySignatures.verifyPayment("order_A", "pay_B", signature.toUpperCase(), SECRET)).isTrue();
    }

    @Test
    void rejectsASignatureForAnotherOrderOrPayment() {
        String signature = RazorpaySignatures.hmacHex("order_A|pay_B", SECRET);
        assertThat(RazorpaySignatures.verifyPayment("order_X", "pay_B", signature, SECRET)).isFalse();
        assertThat(RazorpaySignatures.verifyPayment("order_A", "pay_X", signature, SECRET)).isFalse();
    }

    @Test
    void rejectsTheWrongSecretAndBlankInputs() {
        String signature = RazorpaySignatures.hmacHex("order_A|pay_B", SECRET);
        assertThat(RazorpaySignatures.verifyPayment("order_A", "pay_B", signature, "other")).isFalse();
        assertThat(RazorpaySignatures.verifyPayment("order_A", "pay_B", "", SECRET)).isFalse();
        assertThat(RazorpaySignatures.verifyPayment("order_A", "pay_B", signature, "")).isFalse();
        assertThat(RazorpaySignatures.verifyPayment(null, "pay_B", signature, SECRET)).isFalse();
    }

    @Test
    void webhookSignatureCoversTheExactBody() {
        String body = "{\"event\":\"payment.captured\",\"payload\":{}}";
        String signature = RazorpaySignatures.hmacHex(body, SECRET);
        assertThat(RazorpaySignatures.verifyWebhook(body, signature, SECRET)).isTrue();
        assertThat(RazorpaySignatures.verifyWebhook(body + " ", signature, SECRET)).isFalse();
        assertThat(RazorpaySignatures.verifyWebhook(body.replace("captured", "failed"), signature, SECRET)).isFalse();
        assertThat(RazorpaySignatures.verifyWebhook(body, signature, "other")).isFalse();
    }
}
