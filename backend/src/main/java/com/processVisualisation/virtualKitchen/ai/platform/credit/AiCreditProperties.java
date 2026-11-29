package com.processVisualisation.virtualKitchen.ai.platform.credit;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "ai.credits")
public class AiCreditProperties {

    /** Credits a new account is opened with, once. Credits never reset or expire after that. */
    private int signupGrant = 50;
}
