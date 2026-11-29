package com.processVisualisation.virtualKitchen.billing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * Says at startup whether buying credits is on, and in which Razorpay mode. Test keys on a server running a
 * production profile, or a missing webhook secret, are logged loudly: both silently lose money.
 */
@Component
public class BillingStartupCheck {

    private static final Logger log = LoggerFactory.getLogger(BillingStartupCheck.class);

    private final BillingProperties properties;
    private final Environment environment;

    public BillingStartupCheck(BillingProperties properties, Environment environment) {
        this.properties = properties;
        this.environment = environment;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void report() {
        BillingProperties.Razorpay razorpay = properties.getRazorpay();
        if (!razorpay.isConfigured()) {
            log.info("event=billing_disabled reason=no_razorpay_keys");
            return;
        }
        boolean production = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(p -> p.equalsIgnoreCase("prod") || p.equalsIgnoreCase("production"));
        log.info("event=billing_enabled mode={}", razorpay.isTestMode() ? "test" : "live");
        if (production && razorpay.isTestMode()) {
            log.error("event=billing_misconfigured reason=test_keys_in_production");
        }
        if (razorpay.getWebhookSecret() == null || razorpay.getWebhookSecret().isBlank()) {
            log.error("event=billing_misconfigured reason=no_webhook_secret "
                    + "detail=\"webhooks will be rejected; only the checkout callback and reconciler will credit\"");
        }
    }
}
