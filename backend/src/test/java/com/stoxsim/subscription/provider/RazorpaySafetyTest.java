package com.stoxsim.subscription.provider;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import com.stoxsim.auth.domain.AppUser;
import com.stoxsim.auth.repository.AppUserRepository;
import com.stoxsim.billing.RazorpayMembershipClient;
import com.stoxsim.billing.RazorpayMembershipConfig;
import com.stoxsim.billing.RazorpayMembershipService;
import com.stoxsim.subscription.repository.UserSubscriptionRepository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class RazorpaySafetyTest {
    @Test void disabledNeedsNoCredentialsButEnabledRejectsLiveKeys() {
        assertThatCode(()->new RazorpayTestConfig(false,"","","","","")).doesNotThrowAnyException();
        assertThatThrownBy(()->new RazorpayTestConfig(true,"rzp_live_example","secret","x".repeat(32),"plan_plus","plan_pro"))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->new RazorpayTestConfig(true,"rzp_test_example","secret","short","plan_plus","plan_pro"))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->new RazorpayTestConfig(true,"rzp_test_example","secret","x".repeat(32),"plan_same","plan_same"))
            .isInstanceOf(IllegalStateException.class);
        assertThatCode(()->new com.stoxsim.billing.RazorpayMembershipConfig(false,"","")).doesNotThrowAnyException();
        assertThatThrownBy(()->new com.stoxsim.billing.RazorpayMembershipConfig(true,"rzp_live_example","secret"))
            .isInstanceOf(IllegalStateException.class);
        assertThatCode(()->new com.stoxsim.billing.RazorpayMembershipConfig(true,"rzp_test_example","secret"))
            .doesNotThrowAnyException();
    }
    @Test void signatureCoversExactBytesAndRejectsMalformedOrDifferentSecrets() throws Exception {
        byte[] raw="{\"event\": \"subscription.charged\"}".getBytes(StandardCharsets.UTF_8);
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("test-secret".getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        String signature=HexFormat.of().formatHex(mac.doFinal(raw));
        assertThat(RazorpaySignature.valid(raw,signature,"test-secret")).isTrue();
        assertThat(RazorpaySignature.valid(raw,signature,"another-secret")).isFalse();
        assertThat(RazorpaySignature.valid("{}".getBytes(StandardCharsets.UTF_8),signature,"test-secret")).isFalse();
        assertThat(RazorpaySignature.valid(raw,null,"test-secret")).isFalse();
        assertThat(RazorpaySignature.valid(raw,"not-hex","test-secret")).isFalse();
    }

    @Test void paymentSignatureBindsTheExactOrderAndPaymentIds() throws Exception {
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("test-secret".getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        String signature=HexFormat.of().formatHex(mac.doFinal("order_fixture|pay_fixture".getBytes(StandardCharsets.UTF_8)));
        assertThat(RazorpaySignature.validPayment("order_fixture","pay_fixture",signature,"test-secret")).isTrue();
        assertThat(RazorpaySignature.validPayment("order_other","pay_fixture",signature,"test-secret")).isFalse();
        assertThat(RazorpaySignature.validPayment("order_fixture","pay_other",signature,"test-secret")).isFalse();
        assertThat(RazorpaySignature.validPayment("order_fixture","pay_fixture","bad","test-secret")).isFalse();
    }

    @Test void membershipOverviewKeepsCheckoutDisabledForNonAdministrators() {
        UUID actor = UUID.randomUUID();
        AppUser learner = mock(AppUser.class);
        when(learner.isEmailVerified()).thenReturn(true);
        when(learner.isPlatformAdmin()).thenReturn(false);
        AppUserRepository users = mock(AppUserRepository.class);
        when(users.findById(actor)).thenReturn(Optional.of(learner));
        var service = new RazorpayMembershipService(
            mock(JdbcTemplate.class),
            users,
            mock(UserSubscriptionRepository.class),
            new RazorpayMembershipConfig(true, "rzp_test_fixture", "secret"),
            mock(RazorpayMembershipClient.class),
            mock(PlatformTransactionManager.class),
            Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), ZoneOffset.UTC)
        );

        var overview = service.overview(actor);

        assertThat(overview.enabled()).isFalse();
        assertThat(overview.keyId()).isNull();
        assertThat(overview.pendingOrderId()).isNull();
    }
}
