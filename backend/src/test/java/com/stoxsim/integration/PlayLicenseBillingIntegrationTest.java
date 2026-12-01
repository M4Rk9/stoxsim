package com.stoxsim.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import com.stoxsim.account.repository.VirtualAccountRepository;
import com.stoxsim.auth.domain.AppUser;
import com.stoxsim.auth.repository.AppUserRepository;
import com.stoxsim.billing.GooglePlayClient;
import com.stoxsim.billing.LiveBillingService;
import com.stoxsim.subscription.domain.SubscriptionPlan;
import com.stoxsim.subscription.repository.UserSubscriptionRepository;
import com.stoxsim.subscription.service.SubscriptionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Testcontainers
@ActiveProfiles("play-license-test")
@SpringBootTest(properties = {
    "stoxsim.frontend-url=https://billing-test.example",
    "STOXSIM_PLAY_LICENSE_TEST_EMAILS=tester@stoxsim.test,other-tester@stoxsim.test",
    "stoxsim.billing.play.plus-product=plus",
    "stoxsim.billing.play.pro-product=pro",
    "stoxsim.billing.play.plus-base-plan=monthly",
    "stoxsim.billing.play.pro-base-plan=monthly",
    "stoxsim.billing.play.credentials-file=/not-used-mocked-provider",
    "stoxsim.billing.play.notification-audience=https://api.billing-test.example/api/v1/billing/play/notifications",
    "stoxsim.billing.play.notification-email=push@fixture.iam.gserviceaccount.com",
    "stoxsim.billing.reconciliation-enabled=false",
    "stoxsim.market-data.upstox.stream-enabled=false",
    "stoxsim.market-data.upstox.instrument-sync-on-startup=false",
    "stoxsim.market-data.alpaca.instrument-sync-on-startup=false",
    "stoxsim.market-data.alpaca.polling-enabled=false"
})
class PlayLicenseBillingIntegrationTest {
    @Container @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine")
        .withDatabaseName("stoxsim_play_license_test");

    @DynamicPropertySource
    static void encryptionKey(DynamicPropertyRegistry properties) {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        properties.add("stoxsim.billing.play.token-encryption-key", () -> HexFormat.of().formatHex(key));
    }

    @Autowired LiveBillingService billing;
    @Autowired SubscriptionService subscriptions;
    @Autowired UserSubscriptionRepository subscriptionRows;
    @Autowired AppUserRepository users;
    @Autowired VirtualAccountRepository accounts;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @MockitoBean GooglePlayClient play;

    private UUID tester;
    private Instant expiry;

    @BeforeEach void setup() {
        db.execute("TRUNCATE app_user RESTART IDENTITY CASCADE");
        tester = learner("tester@stoxsim.test", true);
        expiry = Instant.now().plusSeconds(600).truncatedTo(ChronoUnit.SECONDS);
    }

    @Test void rejectsRealAndMalformedPurchasesAndAccountsOutsideTheFixture() {
        UUID outsider = learner("outside@stoxsim.test", true);
        UUID unverified = learner("other-tester@stoxsim.test", false);
        expect(403, () -> billing.playConfig(outsider));
        expect(403, () -> billing.playConfig(unverified));
        expect(403, () -> billing.verifyPlay(outsider, "not-allowed", "plus"));
        verifyNoInteractions(play);

        var purchase = providerPurchase("ACTIVE", "ACKNOWLEDGED");
        when(play.fetch("live-token")).thenReturn(purchase);
        purchase.remove("testPurchase");
        expect(409, () -> billing.verifyPlay(tester, "live-token", "plus"));
        purchase.put("testPurchase", true);
        expect(409, () -> billing.verifyPlay(tester, "live-token", "plus"));
        verify(play, never()).acknowledge(anyString(), anyString());
        assertThat(billing.overview(tester).entries()).isEmpty();
    }

    @Test void retriesAcknowledgmentAndProjectsTheVerifiedLifecycleThroughOneTestEntitlement() throws Exception {
        assertThat(billing.playConfig(tester).licenseTestMode()).isTrue();
        assertThat(billing.overview(tester).razorpayEnabled()).isFalse();
        var purchase = providerPurchase("PENDING", "PENDING");
        when(play.fetch("test-token")).thenReturn(purchase);
        var pending = billing.verifyPlay(tester, "test-token", "plus");
        assertThat(pending.status()).isEqualTo("PENDING");
        assertThat(effectivePlan()).isEqualTo(SubscriptionPlan.FREE);
        verify(play, never()).acknowledge(anyString(), anyString());

        purchase.put("subscriptionState", "SUBSCRIPTION_STATE_ACTIVE");
        doThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Test provider timeout"))
            .doAnswer(invocation -> {
                purchase.put("acknowledgementState", "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED");
                return null;
            }).when(play).acknowledge("plus", "test-token");
        expect(502, () -> billing.verifyPlay(tester, "test-token", "plus"));
        assertThat(effectivePlan()).isEqualTo(SubscriptionPlan.FREE);
        billing.reconcileDue();
        assertThat(effectivePlan()).isEqualTo(SubscriptionPlan.PLUS);
        assertThat(subscriptions.current(tester).billingMode()).isEqualTo("TEST");
        assertThat(subscriptions.current(tester).testAccessUntil()).isEqualTo(expiry);
        assertThat(accounts.findSandboxesByUserId(tester)).hasSize(2)
            .allSatisfy(account -> assertThat(account.isActive()).isTrue());
        assertThat(billing.verifyPlay(tester, "test-token", "plus").id()).isEqualTo(pending.id());
        verify(play, times(2)).acknowledge("plus", "test-token");

        UUID other = learner("other-tester@stoxsim.test", true);
        expect(403, () -> billing.verifyPlay(other, "test-token", "plus"));

        var renewed = expiry.plusSeconds(300);
        ((ObjectNode) purchase.path("lineItems").get(0)).put("expiryTime", renewed.toString());
        assertThat(billing.refresh(tester, pending.id()).accessUntil()).isEqualTo(renewed);

        purchase.put("subscriptionState", "SUBSCRIPTION_STATE_CANCELED");
        byte[] data = json.writeValueAsBytes(Map.of("packageName", "com.stoxsim.app",
            "subscriptionNotification", Map.of("purchaseToken", "test-token")));
        byte[] event = json.writeValueAsBytes(Map.of("message", Map.of("messageId", "fixture-cancellation",
            "data", Base64.getEncoder().encodeToString(data))));
        billing.playNotification(event);
        billing.playNotification(event);
        assertThat(billing.overview(tester).entries().getFirst().status()).isEqualTo("ENDING");
        assertThat(effectivePlan()).isEqualTo(SubscriptionPlan.PLUS);
        assertThat(db.queryForObject("SELECT count(*) FROM billing_event", Integer.class)).isEqualTo(1);

        purchase.put("subscriptionState", "SUBSCRIPTION_STATE_EXPIRED");
        assertThat(billing.refresh(tester, pending.id()).accessUntil()).isNull();
        assertThat(effectivePlan()).isEqualTo(SubscriptionPlan.FREE);
        assertThat(accounts.findSandboxesByUserId(tester)).hasSize(2)
            .allSatisfy(account -> assertThat(account.isActive()).isFalse());
    }

    private ObjectNode providerPurchase(String state, String acknowledgment) {
        var purchase = json.createObjectNode()
            .put("subscriptionState", "SUBSCRIPTION_STATE_" + state)
            .put("acknowledgementState", "ACKNOWLEDGEMENT_STATE_" + acknowledgment);
        purchase.putObject("testPurchase");
        purchase.putObject("externalAccountIdentifiers")
            .put("obfuscatedExternalAccountId", billing.playConfig(tester).obfuscatedAccountId());
        var line = purchase.putArray("lineItems").addObject().put("productId", "plus")
            .put("expiryTime", expiry.toString()).put("latestSuccessfulOrderId", "GPA.fixture");
        line.putObject("offerDetails").put("basePlanId", "monthly");
        line.putObject("autoRenewingPlan").put("autoRenewEnabled", true);
        return purchase;
    }

    private UUID learner(String email, boolean verified) {
        var user = new AppUser(email, "unused-fixture-hash", "Billing fixture");
        if (verified) user.markEmailVerified();
        user = users.saveAndFlush(user);
        subscriptions.initializeFree(user);
        return user.getId();
    }

    private SubscriptionPlan effectivePlan() {
        return subscriptionRows.findByUserId(tester).orElseThrow().effectivePlan();
    }

    private void expect(int code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
            error -> assertThat(error.getStatusCode().value()).isEqualTo(code));
    }
}
