package com.stoxsim.billing;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class RazorpayMembershipConfig {
    public final boolean enabled;
    public final String keyId;
    public final String keySecret;

    public RazorpayMembershipConfig(
        @Value("${stoxsim.billing.membership.enabled:false}") boolean enabled,
        @Value("${stoxsim.billing.membership.key-id:}") String keyId,
        @Value("${stoxsim.billing.membership.key-secret:}") String keySecret
    ) {
        this.enabled = enabled;
        this.keyId = keyId;
        this.keySecret = keySecret;
        if (enabled && (!keyId.matches("rzp_test_[A-Za-z0-9]+") || keySecret.isBlank())) {
            throw new IllegalStateException("One-time membership checkout requires Razorpay test credentials");
        }
    }
}
