package com.stoxsim.integration;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.*;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import com.stoxsim.billing.*;
import com.stoxsim.auth.domain.AppUser;
import com.stoxsim.auth.repository.AppUserRepository;
import com.stoxsim.subscription.service.SubscriptionService;
import com.stoxsim.subscription.domain.SubscriptionPlan;
import com.stoxsim.subscription.repository.UserSubscriptionRepository;
import com.stoxsim.account.repository.VirtualAccountRepository;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Testcontainers
@SpringBootTest(properties={"stoxsim.market-data.upstox.stream-enabled=false","stoxsim.market-data.upstox.instrument-sync-on-startup=false","stoxsim.market-data.alpaca.instrument-sync-on-startup=false","stoxsim.market-data.alpaca.polling-enabled=false","stoxsim.billing.reconciliation-enabled=false","stoxsim.billing.test.reconciliation-enabled=false","stoxsim.security.rate-limit.enabled=false","stoxsim.billing.live.approved=true","stoxsim.billing.live.enabled=true","stoxsim.billing.live.key-id=rzp_live_fixture","stoxsim.billing.live.key-secret=fixture-secret","stoxsim.billing.live.webhook-secret=01234567890123456789012345678901","stoxsim.billing.live.plus-plan=plan_plus","stoxsim.billing.live.pro-plan=plan_pro","stoxsim.billing.play.enabled=true","stoxsim.billing.play.plus-product=plus","stoxsim.billing.play.pro-product=pro","stoxsim.billing.play.plus-base-plan=monthly","stoxsim.billing.play.pro-base-plan=monthly","stoxsim.billing.play.credentials-file=/not-used-mocked-provider","stoxsim.billing.play.notification-audience=https://api.stoxsim.test/api/v1/billing/play/notifications","stoxsim.billing.play.notification-email=push@fixture.iam.gserviceaccount.com"})
class LiveBillingIntegrationTest {
 @org.springframework.test.context.DynamicPropertySource
 static void freshTokenEncryptionKey(org.springframework.test.context.DynamicPropertyRegistry properties) {
  byte[] bytes=new byte[32];new java.security.SecureRandom().nextBytes(bytes);
  String key=HexFormat.of().formatHex(bytes);
  properties.add("stoxsim.billing.play.token-encryption-key",()->key);
 }
 @Test void verifiedPubSubCallbackDoesNotRequireABrowserCsrfToken()throws Exception {
  var mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  byte[] data=json.writeValueAsBytes(Map.of("packageName","com.stoxsim.app","testNotification",Map.of()));
  byte[] body=json.writeValueAsBytes(Map.of("message",Map.of("messageId","csrf_fixture","data",Base64.getEncoder().encodeToString(data))));
  mvc.perform(post("/api/v1/billing/play/notifications").header("Authorization","Bearer google-oidc-fixture")
      .contentType("application/json").content(body)).andExpect(status().isOk());
  verify(notifications).verify("Bearer google-oidc-fixture");
  mvc.perform(post("/api/v1/billing/play/notifications/other")).andExpect(status().isUnauthorized());
 }
 @Container @ServiceConnection static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17-alpine");
 @Autowired JdbcTemplate db;@Autowired AppUserRepository users;@Autowired SubscriptionService subscriptions;@Autowired UserSubscriptionRepository entitlementRows;@Autowired VirtualAccountRepository accounts;
 @Autowired LiveBillingService billing;@Autowired BillingAccountGuard guard;@Autowired PurchaseTokenVault vault;@Autowired ObjectMapper json;@Autowired WebApplicationContext context;
 @Autowired com.stoxsim.common.monitoring.ReleaseMetrics releaseMetrics;
 @Autowired io.micrometer.core.instrument.MeterRegistry meters;
 @org.springframework.test.context.bean.override.mockito.MockitoSpyBean BillingConfig salesConfig;
 @MockitoBean RazorpayLiveClient razorpay;@MockitoBean GooglePlayClient play;@MockitoBean PlayNotificationVerifier notifications;
 UUID actor,other;ObjectNode remote,payment;Instant end;
 @BeforeEach void setup(){db.execute("TRUNCATE app_user RESTART IDENTITY CASCADE");actor=user("buyer");other=user("other");end=Instant.now().plus(Duration.ofDays(30)).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);when(razorpay.create(anyString(),any())).thenAnswer(c->{remote=razor(c.getArgument(1),"created",0);return remote;});when(razorpay.fetch(anyString())).thenAnswer(c->remote);when(razorpay.invoices(anyString())).thenAnswer(c->json.readTree("{\"items\":[]}"));}
 UUID user(String label){var user=new AppUser(label+"@stoxsim.test","unused-hash","Buyer");user.markEmailVerified();user=users.saveAndFlush(user);subscriptions.initializeFree(user);return user.getId();}
 ObjectNode razor(UUID id,String state,int count){var n=json.createObjectNode();n.put("id","sub_fixture");n.put("plan_id","plan_plus");n.put("quantity",1);n.put("status",state);n.put("paid_count",count);n.put("current_end",end.getEpochSecond());n.put("remaining_count",11);n.putObject("notes").put("stoxsim_billing_reference",id.toString());return n;}
 void paid(LiveBillingService.Entry entry){remote=razor(entry.id(),"active",1);var invoice=json.createObjectNode();invoice.put("id","inv_fixture");invoice.put("subscription_id","sub_fixture");invoice.put("status","paid");invoice.put("payment_id","pay_fixture");invoice.put("paid_at",Instant.now().getEpochSecond());var list=json.createObjectNode();list.putArray("items").add(invoice);when(razorpay.invoices(anyString())).thenReturn(list);payment=json.createObjectNode();payment.put("id","pay_fixture");payment.put("invoice_id","inv_fixture");payment.put("currency","INR");payment.put("amount",19900);payment.put("amount_refunded",0);payment.put("status","captured");when(razorpay.payment("pay_fixture")).thenAnswer(c->payment);}
 ObjectNode playResource(UUID owner,String state,String ack){var n=json.createObjectNode();n.put("subscriptionState",state);n.put("acknowledgementState",ack);n.putObject("externalAccountIdentifiers").put("obfuscatedExternalAccountId",billing.playConfig(owner).obfuscatedAccountId());var line=n.putArray("lineItems").addObject();line.put("productId","plus");line.put("expiryTime",end.toString());line.put("latestSuccessfulOrderId","GPA.fixture");line.putObject("offerDetails").put("basePlanId","monthly");line.putObject("autoRenewingPlan").put("autoRenewEnabled",true);return n;}
 void expectStatus(int expected,Runnable action){assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,e->assertThat(e.getStatusCode().value()).isEqualTo(expected));}
 @Test void checkoutReservationsAreRetrySafeAndCannotCrossAccounts() {
  UUID key = UUID.randomUUID();
  var entry = billing.create(actor, "PLUS", key);
  assertThat(billing.create(actor, "PLUS", key).id()).isEqualTo(entry.id());
  verify(razorpay, times(1)).create(anyString(), any());
  expectStatus(409, () -> billing.create(actor, "PLUS", UUID.randomUUID()));
  expectStatus(409, () -> billing.create(actor, "PRO", key));
  expectStatus(404, () -> billing.refresh(other, entry.id()));
 }

 @Test void overlappingVerifiedPaymentsRetainTheHighestValidTierUntilItEnds() {
  var checkout = billing.create(actor, "PLUS", UUID.randomUUID());
  var purchase = playResource(actor, "SUBSCRIPTION_STATE_ACTIVE", "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED");
  ((ObjectNode) purchase.path("lineItems").get(0)).put("productId", "pro");
  when(play.fetch("racing-play-token")).thenReturn(purchase);
  billing.verifyPlay(actor, "racing-play-token", "pro");
  paid(checkout);
  billing.refresh(actor, checkout.id());
  assertThat(subscriptions.current(actor).effectivePlan()).isEqualTo(SubscriptionPlan.PRO);
  expectStatus(409, () -> billing.create(actor, "PLUS", UUID.randomUUID()));
  purchase.put("subscriptionState", "SUBSCRIPTION_STATE_EXPIRED");
  billing.verifyPlay(actor, "racing-play-token", "pro");
  assertThat(subscriptions.current(actor).effectivePlan()).isEqualTo(SubscriptionPlan.PLUS);
  billing.verifyPlay(actor, "racing-play-token", "pro");
  assertThat(subscriptions.current(actor).effectivePlan()).isEqualTo(SubscriptionPlan.PLUS);
  assertThat(billing.overview(actor).entries()).hasSize(2);
 }

 @Test void ambiguousCreationPersistsAndOnlyMatchingReferenceCanReconcile(){doThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Timeout")).when(razorpay).create(anyString(),any());UUID key=UUID.randomUUID();expectStatus(502,()->billing.create(actor,"PLUS",key));var entry=billing.create(actor,"PLUS",key);assertThat(entry.status()).isEqualTo("CREATING");remote=razor(UUID.randomUUID(),"active",1);expectStatus(502,()->billing.reconcile(actor,entry.id(),"sub_fixture"));remote=razor(entry.id(),"created",0);assertThat(billing.reconcile(actor,entry.id(),"sub_fixture").status()).isEqualTo("PENDING");verify(razorpay,times(1)).create(anyString(),any());}
 @Test void knownRazorpayCheckoutIsRecoverableAfterStatusReadFailure() {
  UUID key=UUID.randomUUID();
  when(razorpay.fetch(anyString())).thenThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Unavailable"));
  var checkout=billing.create(actor,"PLUS",key);
  assertThat(checkout.canReopen()).isTrue();
  assertThat(checkout.providerReference()).isEqualTo("sub_fixture");
  expectStatus(502,()->billing.refresh(actor,checkout.id()));
  assertThat(billing.overview(actor).checkoutBlocked()).isTrue();
  assertThat(billing.create(actor,"PLUS",key).providerReference()).isEqualTo("sub_fixture");
  doReturn(remote).when(razorpay).fetch("sub_fixture");
  assertThat(billing.refresh(actor,checkout.id()).canReopen()).isTrue();
  verify(razorpay,times(1)).create(anyString(),any());
 }

 @Test void supportCanCloseOnlyOldUncreatedCheckoutsAndAuditTheAction() {
  UUID key=UUID.randomUUID();
  doThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Timeout"))
      .when(razorpay).create(anyString(),any());
  expectStatus(502,()->billing.create(actor,"PLUS",key));
  var checkout=billing.create(actor,"PLUS",key);
  expectStatus(403,()->billing.supportRecover(other,checkout.id(),"sub_fixture"));
  expectStatus(403,()->billing.supportCloseUncreated(other,checkout.id()));
  db.update("UPDATE app_user SET platform_role='ADMIN' WHERE id=?",other);
  expectStatus(409,()->billing.supportCloseUncreated(other,checkout.id()));
  db.update("UPDATE billing_purchase SET created_at=now()-interval '25 hours' WHERE id=?",checkout.id());
  assertThat(billing.supportCloseUncreated(other,checkout.id()).status()).isEqualTo("EXPIRED");
  expectStatus(409,()->billing.supportRecover(other,checkout.id(),"sub_fixture"));
  assertThat(billing.overview(actor).checkoutBlocked()).isFalse();
  assertThat(db.queryForObject("SELECT support_actor_id FROM billing_event WHERE purchase_id=? AND event_type=?",
      UUID.class,checkout.id(),"UNCREATED_CHECKOUT_CLOSED")).isEqualTo(other);
 }

 @Test void paidAccessSurvivesProviderCancellationAndClearsCheckoutWhenPeriodEnds() {
  var checkout=billing.create(actor,"PLUS",UUID.randomUUID());
  paid(checkout);
  billing.refresh(actor,checkout.id());
  remote.put("status","cancelled");
  assertThat(billing.refresh(actor,checkout.id()).status()).isEqualTo("ENDING");
  assertThat(billing.overview(actor).checkoutBlocked()).isTrue();
  db.update("UPDATE billing_purchase SET paid_through=now()-interval '1 day' WHERE id=?",checkout.id());
  assertThat(billing.refresh(actor,checkout.id()).status()).isEqualTo("EXPIRED");
  assertThat(billing.overview(actor).checkoutBlocked()).isFalse();
  doAnswer(call -> razor(call.getArgument(1),"created",0).put("id","sub_next"))
      .when(razorpay).create(anyString(),any());
  var nextCheckout=billing.create(actor,"PLUS",UUID.randomUUID());
  assertThat(nextCheckout.providerReference()).isEqualTo("sub_next");
  assertThat(nextCheckout.id()).isNotEqualTo(checkout.id());
  assertThat(subscriptions.current(actor).effectivePlan()).isEqualTo(SubscriptionPlan.FREE);
  assertThat(accounts.findSandboxesByUserId(actor)).allMatch(account->!account.isActive());
 }

 @Test void initialPlayNotificationAndRestoreShareOneVerifiedEntitlement() throws Exception {
  var resource=playResource(actor,"SUBSCRIPTION_STATE_PENDING","ACKNOWLEDGEMENT_STATE_PENDING");
  when(play.fetch("initial-play-token")).thenReturn(resource);
  billing.playNotification(playEvent("initial_pending", Map.of("purchaseToken","initial-play-token")));
  assertThat(subscriptions.current(actor).effectivePlan()).isEqualTo(SubscriptionPlan.FREE);
  assertThat(billing.overview(actor).checkoutBlocked()).isTrue();
  resource.put("subscriptionState","SUBSCRIPTION_STATE_ACTIVE");
  doAnswer(call->{resource.put("acknowledgementState","ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED");return null;})
      .when(play).acknowledge("plus","initial-play-token");
  byte[] event=playEvent("initial_paid",Map.of("purchaseToken","initial-play-token"));
  billing.playNotification(event);
  billing.playNotification(event);
  var restored=billing.verifyPlay(actor,"initial-play-token","plus");
  assertThat(restored.id()).isEqualTo(billing.overview(actor).entries().getFirst().id());
  assertThat(billing.overview(actor).entries()).hasSize(1);
  verify(play,times(1)).acknowledge("plus","initial-play-token");
  var plan=subscriptions.current(actor);
  assertThat(plan.effectivePlan()).isEqualTo(SubscriptionPlan.PLUS);
  assertThat(plan.entitlements().finwizTier()).isEqualTo("EXPANDED");
  assertThat(plan.entitlements().scenarioCredits()).isEqualTo(10);
  assertThat(accounts.findSandboxesByUserId(actor)).hasSize(2).allMatch(account->account.isActive());
  expectStatus(409,()->billing.create(actor,"PLUS",UUID.randomUUID()));
 }

 @Test void pausedWebsiteSalesStillReconcilePaidAccessAndAllowCancellation() {
  var entry = billing.create(actor, "PLUS", UUID.randomUUID());
  doReturn(false).when(salesConfig).razorpaySalesEnabled(any());
  var overview = billing.overview(actor);
  assertThat(overview.razorpayEnabled()).isFalse();
  assertThat(overview.googlePlayEnabled()).isTrue();
  assertThat(overview.keyId()).isNull();
  assertThat(overview.entries().getFirst().canReopen()).isFalse();
  expectStatus(503, () -> billing.create(other, "PRO", UUID.randomUUID()));
  verify(razorpay, times(1)).create(anyString(), any());
  paid(entry);
  billing.reconcileDue();
  assertThat(subscriptions.current(actor).effectivePlan()).isEqualTo(SubscriptionPlan.PLUS);
  when(razorpay.cancel("sub_fixture", true)).thenAnswer(call -> remote);
  assertThat(billing.cancel(actor, entry.id()).accessUntil()).isEqualTo(end);
 }

 @Test void pausedPlaySalesStillAcceptPreviouslyPaidPurchasesFromNotificationsAndRestore() {
  var resource = playResource(actor, "SUBSCRIPTION_STATE_ACTIVE", "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED");
  doReturn(false).when(salesConfig).playSalesEnabled(any());
  assertThat(billing.overview(actor).googlePlayEnabled()).isFalse();
  assertThat(billing.overview(actor).razorpayEnabled()).isTrue();
  var config = billing.playConfig(actor);
  assertThat(config.enabled()).isFalse();
  assertThat(config.restoreEnabled()).isTrue();
  when(play.fetch("completed-token")).thenReturn(resource);
  billing.playNotification(playEvent("paused-sales-event", Map.of("purchaseToken", "completed-token")));
  var restored = billing.verifyPlay(actor, "completed-token", "plus");
  assertThat(restored.accessUntil()).isEqualTo(end);
  assertThat(subscriptions.current(actor).effectivePlan()).isEqualTo(SubscriptionPlan.PLUS);
  assertThat(billing.overview(actor).entries()).hasSize(1);
 }

 @Test void sameAccountCanResubscribeWithALinkToAnExpiredPlayAgreement() {
  var old=playResource(actor,"SUBSCRIPTION_STATE_ACTIVE","ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED");
  when(play.fetch("old-play-token")).thenReturn(old);
  billing.verifyPlay(actor,"old-play-token","plus");
  var replacement=playResource(actor,"SUBSCRIPTION_STATE_ACTIVE","ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED")
      .put("linkedPurchaseToken","old-play-token");
  when(play.fetch("new-play-token")).thenReturn(replacement);
  expectStatus(409,()->billing.verifyPlay(actor,"new-play-token","plus"));
  old.put("subscriptionState","SUBSCRIPTION_STATE_EXPIRED");
  billing.verifyPlay(actor,"old-play-token","plus");
  assertThat(billing.verifyPlay(actor,"new-play-token","plus").status()).isEqualTo("ACTIVE");
  assertThat(billing.overview(actor).entries()).hasSize(2);
 }

 private byte[] playEvent(String id, Map<String,String> subscription) {
  byte[] data=json.writeValueAsBytes(Map.of("packageName","com.stoxsim.app","subscriptionNotification",subscription));
  return json.writeValueAsBytes(Map.of("message",Map.of("messageId",id,"data",Base64.getEncoder().encodeToString(data))));
 }

 @Test void capturedPaymentGrantsSeparatePortfoliosAndPreservesCreditsOnReplay(){var entry=billing.create(actor,"PLUS",UUID.randomUUID());paid(entry);assertThat(billing.refresh(actor,entry.id()).accessUntil()).isEqualTo(end);assertThat(entitlementRows.findByUserId(actor).orElseThrow().effectivePlan()).isEqualTo(SubscriptionPlan.PLUS);assertThat(accounts.findSandboxesByUserId(actor)).hasSize(2);db.update("UPDATE user_subscription SET scenario_paid_used=3 WHERE user_id=?",actor);billing.refresh(actor,entry.id());assertThat(db.queryForObject("SELECT scenario_paid_used FROM user_subscription WHERE user_id=?",Integer.class,actor)).isEqualTo(3);payment.put("status","authorized");assertThat(billing.refresh(actor,entry.id()).accessUntil()).isNull();}
 @Test void fixedGraceAndOutageCannotExtendExpiredAccess(){var entry=billing.create(actor,"PLUS",UUID.randomUUID());paid(entry);billing.refresh(actor,entry.id());remote.put("status","pending");assertThat(billing.refresh(actor,entry.id()).accessUntil()).isEqualTo(end.plus(Duration.ofHours(72)));assertThat(billing.refresh(actor,entry.id()).accessUntil()).isEqualTo(end.plus(Duration.ofHours(72)));db.update("UPDATE billing_purchase SET access_until=?,paid_through=? WHERE id=?",Timestamp.from(Instant.now().minusSeconds(1)),Timestamp.from(Instant.now().minus(Duration.ofDays(4))),entry.id());when(razorpay.fetch(anyString())).thenThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Unavailable"));billing.reconcileDue();assertThat(entitlementRows.findByUserId(actor).orElseThrow().effectivePlan()).isEqualTo(SubscriptionPlan.FREE);assertThat(accounts.findSandboxesByUserId(actor)).allMatch(a->!a.isActive());}
 @Test void renewalRequiresANewCapturedChargeAndRefillsOnce() {
  var entry=billing.create(actor,"PLUS",UUID.randomUUID());
  paid(entry);
  billing.refresh(actor,entry.id());
  db.update("UPDATE user_subscription SET scenario_paid_used=3 WHERE user_id=?",actor);
  Instant next=end.plus(Duration.ofDays(30));
  remote.put("current_end",next.getEpochSecond()).put("paid_count",2);
  assertThat(billing.refresh(actor,entry.id()).accessUntil()).isEqualTo(end);
  var invoice=json.createObjectNode().put("id","inv_next").put("payment_id","pay_next")
      .put("subscription_id","sub_fixture").put("paid_at",next.getEpochSecond()).put("status","paid");
  var list=json.createObjectNode();
  list.putArray("items").add(invoice);
  when(razorpay.invoices("sub_fixture")).thenReturn(list);
  payment.put("id","pay_next").put("invoice_id","inv_foreign");
  when(razorpay.payment("pay_next")).thenReturn(payment);
  expectStatus(502,()->billing.refresh(actor,entry.id()));
  payment.put("invoice_id","inv_next");
  assertThat(billing.refresh(actor,entry.id()).accessUntil()).isEqualTo(next);
  assertThat(db.queryForObject("SELECT scenario_paid_used FROM user_subscription WHERE user_id=?",Integer.class,actor)).isZero();
 }
 @Autowired RazorpayLiveActivation activation;
 @Test void liveStartupRetiresTestAccessAndPreservesRealPurchase() {
  var entry=billing.create(actor,"PLUS",UUID.randomUUID());
  paid(entry);
  billing.refresh(actor,entry.id());
  db.update("UPDATE user_subscription SET membership_access_until=? WHERE user_id IN (?,?)",Timestamp.from(end),actor,other);
  UUID testId=UUID.randomUUID();
  db.update("""
      INSERT INTO razorpay_test_subscription(id,user_id,request_key,plan,provider_plan_id,provider_id,status,benefits_enabled)
      VALUES (?,?,?,'PRO','plan_test','sub_test','active',true)
      """,testId,other,UUID.randomUUID());
  db.update("""
      UPDATE user_subscription SET plan='PRO',subscription_status='ACTIVE',billing_provider='RAZORPAY_TEST',
        provider_customer_reference='test_customer',provider_subscription_reference='sub_test',test_access_until=? WHERE user_id=?
      """,Timestamp.from(end),other);
  activation.run(null);
  activation.run(null);
  assertThat(subscriptions.current(actor).effectivePlan()).isEqualTo(SubscriptionPlan.PLUS);
  assertThat(subscriptions.current(other).effectivePlan()).isEqualTo(SubscriptionPlan.FREE);
  assertThat(db.queryForObject("SELECT benefits_enabled FROM razorpay_test_subscription WHERE id=?",Boolean.class,testId)).isFalse();
 }
 @Test void verifyCheckoutUsesStoredSubscriptionAndStillRequiresCapturedInvoice() throws Exception {
  var entry=billing.create(actor,"PLUS",UUID.randomUUID());
  var mac=Mac.getInstance("HmacSHA256");
  mac.init(new SecretKeySpec("fixture-secret".getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
  String signature=HexFormat.of().formatHex(mac.doFinal("pay_fixture|sub_fixture".getBytes(StandardCharsets.UTF_8)));
  expectStatus(404,()->billing.verifyCheckout(other,entry.id(),"pay_fixture",signature));
  expectStatus(400,()->billing.verifyCheckout(actor,entry.id(),"pay_other",signature));
  assertThat(billing.verifyCheckout(actor,entry.id(),"pay_fixture",signature).accessUntil()).isNull();
  paid(entry);
  assertThat(billing.verifyCheckout(actor,entry.id(),"pay_fixture",signature).accessUntil()).isEqualTo(end);
  assertThat(billing.verifyCheckout(actor,entry.id(),"pay_fixture",signature).accessUntil()).isEqualTo(end);
  assertThat(db.queryForObject("SELECT count(*) FROM billing_charge",Integer.class)).isOne();
 }
 @Test void cancellationRequiresAcknowledgementAndIsIdempotent(){var entry=billing.create(actor,"PLUS",UUID.randomUUID());paid(entry);billing.refresh(actor,entry.id());expectStatus(409,()->guard.requireDeletionAllowed(actor));when(razorpay.cancel("sub_fixture",true)).thenThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Timeout"));expectStatus(502,()->billing.cancel(actor,entry.id()));expectStatus(409,()->guard.requireDeletionAllowed(actor));doAnswer(c->remote).when(razorpay).cancel("sub_fixture",true);var canceled=billing.cancel(actor,entry.id());assertThat(canceled.cancellationStatus()).isEqualTo("CONFIRMED");assertThat(canceled.accessUntil()).isEqualTo(end);guard.requireDeletionAllowed(actor);billing.cancel(actor,entry.id());verify(razorpay,times(2)).cancel("sub_fixture",true);}
 @Test void anExistingPlayTokenKeepsItsOriginalBasePlan() {
  var first=playResource(actor,"SUBSCRIPTION_STATE_ACTIVE","ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED");
  when(play.fetch("existing-token")).thenReturn(first);
  var entry=billing.verifyPlay(actor,"existing-token","plus");
  var line=(ObjectNode) first.path("lineItems").get(0).path("offerDetails");
  line.put("basePlanId","legacy-monthly");
  db.update("UPDATE billing_purchase SET play_base_plan=NULL WHERE id=?",entry.id());
  assertThat(billing.refresh(actor,entry.id()).status()).isEqualTo("ACTIVE");
  assertThat(db.queryForObject("SELECT play_base_plan FROM billing_purchase WHERE id=?",String.class,entry.id()))
      .isEqualTo("legacy-monthly");
  when(play.fetch("untracked-token")).thenReturn(first);
  expectStatus(409,()->billing.verifyPlay(actor,"untracked-token","plus"));
 }
 @Test void verifiedProWebsitePaymentUsesProCatalogPriceAndBenefits() {
  when(razorpay.create(eq("PRO"), any())).thenAnswer(call -> {
   remote = razor(call.getArgument(1), "created", 0).put("plan_id", "plan_pro");
   return remote;
  });
  var entry = billing.create(actor, "PRO", UUID.randomUUID());
  paid(entry);
  remote.put("plan_id", "plan_pro");
  payment.put("amount", 49900);
  billing.refresh(actor, entry.id());
  assertThat(subscriptions.current(actor).effectivePlan()).isEqualTo(SubscriptionPlan.PRO);
  assertThat(subscriptions.current(actor).entitlements().scenarioCredits()).isEqualTo(50);
 }
 @Test void historicalRazorpayChargeRetainsAgreedPrice() {
  var entry=billing.create(actor,"PLUS",UUID.randomUUID());
  db.update("UPDATE billing_purchase SET agreed_amount_paise=9900 WHERE id=?",entry.id());
  paid(entry);
  payment.put("amount",9900);
  assertThat(billing.refresh(actor,entry.id()).status()).isEqualTo("ACTIVE");
  assertThat(entitlementRows.findByUserId(actor).orElseThrow().effectivePlan()).isEqualTo(SubscriptionPlan.PLUS);
 }
 @Test void refundRevokesButDoesNotClaimRenewalStopped(){var entry=billing.create(actor,"PLUS",UUID.randomUUID());paid(entry);billing.refresh(actor,entry.id());payment.put("amount_refunded",19900).put("status","refunded");assertThat(billing.refresh(actor,entry.id()).status()).isEqualTo("REVOKED");assertThat(entitlementRows.findByUserId(actor).orElseThrow().effectivePlan()).isEqualTo(SubscriptionPlan.FREE);expectStatus(409,()->guard.requireDeletionAllowed(actor));when(razorpay.cancel("sub_fixture",true)).thenReturn(remote);billing.cancel(actor,entry.id());guard.requireDeletionAllowed(actor);}
 @Test void signedWebhookDeduplicatesAndFetchesCurrentState()throws Exception{var entry=billing.create(actor,"PLUS",UUID.randomUUID());paid(entry);billing.refresh(actor,entry.id());byte[] raw=json.writeValueAsBytes(Map.of("event","subscription.activated","payload",Map.of("subscription",Map.of("entity",remote))));expectStatus(401,()->billing.razorpayWebhook(raw,"bad","evt_1"));remote.put("status","halted");billing.razorpayWebhook(raw,sign(raw),"evt_1");assertThat(entitlementRows.findByUserId(actor).orElseThrow().effectivePlan()).isEqualTo(SubscriptionPlan.FREE);clearInvocations(razorpay);billing.razorpayWebhook(raw,sign(raw),"evt_1");verify(razorpay,never()).fetch(anyString());}
 @Test void playAcknowledgesEncryptsAndRejectsCrossAccountRestore(){var pending=playResource(actor,"SUBSCRIPTION_STATE_ACTIVE","ACKNOWLEDGEMENT_STATE_PENDING");var ack=playResource(actor,"SUBSCRIPTION_STATE_ACTIVE","ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED");when(play.fetch("opaque-token")).thenReturn(pending,pending,ack);var entry=billing.verifyPlay(actor,"opaque-token","plus");verify(play).acknowledge("plus","opaque-token");assertThat(entry.accessUntil()).isEqualTo(end);assertThat(entry.providerReference()).isNull();String encrypted=db.queryForObject("SELECT encrypted_token FROM billing_purchase WHERE id=?",String.class,entry.id());assertThat(encrypted).doesNotContain("opaque-token");assertThat(vault.decrypt(encrypted)).isEqualTo("opaque-token");expectStatus(403,()->billing.verifyPlay(other,"opaque-token","plus"));assertThat(guard.export(actor).toString()).doesNotContain(encrypted);}
 @Test void failedPlayAcknowledgmentIsRetriedByReconciliationWithoutTheApp(){
  var purchase=playResource(actor,"SUBSCRIPTION_STATE_ACTIVE","ACKNOWLEDGEMENT_STATE_PENDING");
  when(play.fetch("retry-token")).thenReturn(purchase);
  doThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Timeout"))
      .doAnswer(call->{purchase.put("acknowledgementState","ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED");return null;})
      .when(play).acknowledge("plus","retry-token");

  expectStatus(502,()->billing.verifyPlay(actor,"retry-token","plus"));
  var pending=billing.overview(actor).entries().getFirst();
  assertThat(pending.status()).isEqualTo("PENDING");
  assertThat(pending.accessUntil()).isNull();
  assertThat(entitlementRows.findByUserId(actor).orElseThrow().effectivePlan()).isEqualTo(SubscriptionPlan.FREE);
  expectStatus(409,()->billing.create(actor,"PLUS",UUID.randomUUID()));

  billing.reconcileDue();
  billing.reconcileDue();
  var active=billing.overview(actor).entries().getFirst();
  assertThat(active.id()).isEqualTo(pending.id());
  assertThat(active.accessUntil()).isEqualTo(end);
  assertThat(entitlementRows.findByUserId(actor).orElseThrow().effectivePlan()).isEqualTo(SubscriptionPlan.PLUS);
  verify(play,times(2)).acknowledge("plus","retry-token");
 }
 @Test void releaseMetricsUseVerifiedAccessAndExposeOnlyAggregateBillingData(){
  var purchase=billing.create(actor,"PLUS",UUID.randomUUID());
  paid(purchase);
  billing.refresh(actor,purchase.id());

  releaseMetrics.collect();
  assertThat(meters.get("stoxsim.subscription.learners").tag("plan","PLUS").gauge().value()).isEqualTo(1);
  assertThat(meters.get("stoxsim.subscription.learners").tag("plan","FREE").gauge().value()).isEqualTo(1);
  assertThat(meters.get("stoxsim.billing.charges.30d.paise").tag("kind","captured").gauge().value()).isEqualTo(19900);
  assertThat(meters.get("stoxsim.referral.ledger.mismatches").tag("kind","account").gauge().value()).isZero();

  db.update("UPDATE billing_purchase SET access_until=now()-interval '1 second' WHERE id=?",purchase.id());
  db.update("UPDATE user_subscription SET billing_access_until=now()-interval '1 second' WHERE user_id=?",actor);
  releaseMetrics.collect();
  assertThat(meters.get("stoxsim.subscription.learners").tag("plan","PLUS").gauge().value()).isZero();
  assertThat(meters.get("stoxsim.billing.purchases").tags("provider","RAZORPAY","plan","PLUS","state","NO_ACCESS").gauge().value()).isEqualTo(1);
 }
 @Test void playPendingAndExpiredNeverGrantAccess(){var remote=playResource(actor,"SUBSCRIPTION_STATE_PENDING","ACKNOWLEDGEMENT_STATE_PENDING");when(play.fetch("pending-token")).thenAnswer(c->remote);var entry=billing.verifyPlay(actor,"pending-token","plus");assertThat(entry.accessUntil()).isNull();verify(play,never()).acknowledge(anyString(),anyString());remote.put("subscriptionState","SUBSCRIPTION_STATE_ACTIVE").put("acknowledgementState","ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED");assertThat(billing.refresh(actor,entry.id()).accessUntil()).isEqualTo(end);remote.put("subscriptionState","SUBSCRIPTION_STATE_EXPIRED");assertThat(billing.refresh(actor,entry.id()).accessUntil()).isNull();}
 @Test void testPurchasesAndIncorrectBasePlansCannotGrantProductionBenefits(){var remote=playResource(actor,"SUBSCRIPTION_STATE_ACTIVE","ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED");remote.putObject("testPurchase");when(play.fetch(anyString())).thenReturn(remote);expectStatus(409,()->billing.verifyPlay(actor,"test-token","plus"));remote.remove("testPurchase");((ObjectNode)remote.path("lineItems").get(0).path("offerDetails")).put("basePlanId","wrong");expectStatus(409,()->billing.verifyPlay(actor,"wrong-product","plus"));assertThat(db.queryForObject("SELECT count(*) FROM billing_purchase",Integer.class)).isZero();}
 @Test void localDeadlineProtectsAccountsWithoutReconciliation(){var entry=billing.create(actor,"PLUS",UUID.randomUUID());paid(entry);billing.refresh(actor,entry.id());db.update("UPDATE user_subscription SET billing_access_until=now()-interval '1 second' WHERE user_id=?",actor);db.update("UPDATE virtual_account SET billing_access_until=now()-interval '1 second' WHERE user_id=?",actor);assertThat(entitlementRows.findByUserId(actor).orElseThrow().effectivePlan()).isEqualTo(SubscriptionPlan.FREE);assertThat(accounts.findSandboxesByUserId(actor)).allMatch(a->!a.isActive());expectStatus(403,()->billing.revenue(actor));}
 @Test void authoritativeVoidedOrderRevokesEvenWhenSubscriptionStillActive()throws Exception{var remote=playResource(actor,"SUBSCRIPTION_STATE_ACTIVE","ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED");when(play.fetch("token")).thenReturn(remote);var entry=billing.verifyPlay(actor,"token","plus");byte[] payload=json.writeValueAsBytes(Map.of("packageName","com.stoxsim.app","voidedPurchaseNotification",Map.of("purchaseToken","token","orderId","GPA.fixture","productType",1)));byte[] raw=json.writeValueAsBytes(Map.of("message",Map.of("messageId","play_1","data",Base64.getEncoder().encodeToString(payload))));expectStatus(502,()->billing.playNotification(raw));when(play.wasVoided("token","GPA.fixture")).thenReturn(true);billing.playNotification(raw);assertThat(billing.overview(actor).entries().getFirst().status()).isEqualTo("REVOKED");assertThat(entitlementRows.findByUserId(actor).orElseThrow().effectivePlan()).isEqualTo(SubscriptionPlan.FREE);clearInvocations(play);billing.playNotification(raw);verify(play,never()).fetch(anyString());}
 @Test void publicCallbackIsExactPostAndStillRequiresOidc()throws Exception{var mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();doThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Unverified Play notification")).when(notifications).verify("Bearer invalid");mvc.perform(post("/api/v1/billing/play/notifications").header("Authorization","Bearer invalid").content("{}")).andExpect(status().isUnauthorized());verify(notifications).verify("Bearer invalid");mvc.perform(get("/api/v1/billing/play/notifications")).andExpect(status().isUnauthorized());mvc.perform(post("/api/v1/billing/play/verify").content("{}")).andExpect(status().isUnauthorized());mvc.perform(get("/api/v1/billing")).andExpect(status().isUnauthorized());mvc.perform(post("/api/v1/billing/razorpay/webhook").content("{}")).andExpect(status().isUnauthorized());}
 @Test void verifiedGraceUsesTheSameDeadlineForFinwizAndSandboxesWithoutRefillingCredits(){
  var entry=billing.create(actor,"PLUS",UUID.randomUUID());paid(entry);billing.refresh(actor,entry.id());
  var expired=Instant.now().minus(Duration.ofHours(1)).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
  db.update("UPDATE billing_purchase SET paid_through=? WHERE id=?",Timestamp.from(expired),entry.id());
  db.update("UPDATE user_subscription SET current_period_end=?,scenario_paid_used=3 WHERE user_id=?",Timestamp.from(expired),actor);
  remote.put("status","pending");billing.refresh(actor,entry.id());
  var subscription=entitlementRows.findByUserId(actor).orElseThrow();
  assertThat(subscription.getCurrentPeriodEnd()).isEqualTo(expired);
  assertThat(subscription.effectiveFinwizPlan(Instant.now())).isEqualTo(SubscriptionPlan.PLUS);
  assertThat(accounts.findSandboxesByUserId(actor)).allMatch(a->a.isActive());
  assertThat(db.queryForObject("SELECT scenario_paid_used FROM user_subscription WHERE user_id=?",Integer.class,actor)).isEqualTo(3);
 }
 @Test void liveAccessClearsAnExpiredTestSandboxDeadline(){
  var entry=billing.create(actor,"PLUS",UUID.randomUUID());paid(entry);billing.refresh(actor,entry.id());
  db.update("UPDATE virtual_account SET test_trading_until=now()-interval '1 day' WHERE user_id=? AND account_kind='SANDBOX'",actor);
  assertThat(accounts.findSandboxesByUserId(actor)).allMatch(a->!a.isActive());
  billing.refresh(actor,entry.id());
  assertThat(accounts.findSandboxesByUserId(actor)).allSatisfy(a->{assertThat(a.isActive()).isTrue();assertThat(a.getTestTradingUntil()).isNull();});
 }
 @Test void restartedPlayRenewalClearsCancellationAndBlocksDeletion(){
  var remote=playResource(actor,"SUBSCRIPTION_STATE_ACTIVE","ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED");
  when(play.fetch("restart-token")).thenAnswer(c->remote);
  var entry=billing.verifyPlay(actor,"restart-token","plus");
  remote.put("subscriptionState","SUBSCRIPTION_STATE_CANCELED");
  assertThat(billing.refresh(actor,entry.id()).cancellationStatus()).isEqualTo("CONFIRMED");
  guard.requireDeletionAllowed(actor);
  remote.put("subscriptionState","SUBSCRIPTION_STATE_ACTIVE");
  // Deletion must detect a provider restart even before any RTDN or manual refresh.
  expectStatus(409,()->guard.requireDeletionAllowed(actor));
  assertThat(billing.overview(actor).entries().getFirst().cancellationStatus()).isEqualTo("NONE");
  db.update("UPDATE billing_purchase SET cancellation_status='CONFIRMED' WHERE id=?",entry.id());
  expectStatus(409,()->guard.requireDeletionAllowed(actor));
 }
 @Test void refundForAnUnobservedOlderInvoiceResolvesItsOwnerAndRevokesAccess()throws Exception{
  historicalChargeNotice("refund.processed",true);
 }
 @Test void disputeForAnUnobservedOlderInvoiceResolvesItsOwnerAndRevokesAccess()throws Exception{
  historicalChargeNotice("payment.dispute.created",false);
 }
 void historicalChargeNotice(String event,boolean refunded)throws Exception{
  var entry=billing.create(actor,"PLUS",UUID.randomUUID());paid(entry);billing.refresh(actor,entry.id());
  var older=payment.deepCopy();older.put("id","pay_older").put("invoice_id","inv_older");
  if(refunded)older.put("amount_refunded",19900).put("status","refunded");
  when(razorpay.payment("pay_older")).thenReturn(older);
  var invoice=json.createObjectNode().put("id","inv_older").put("payment_id","pay_older").put("subscription_id","sub_fixture").put("status","paid").put("paid_at",Instant.now().minus(Duration.ofDays(30)).getEpochSecond());
  when(razorpay.invoice("inv_older")).thenReturn(invoice);
  var entity=json.createObjectNode().put("id",refunded?"rfnd_older":"disp_older").put("payment_id","pay_older").put("status","open");
  if(!refunded)when(razorpay.dispute("disp_older")).thenReturn(entity);
  byte[] raw=json.writeValueAsBytes(Map.of("event",event,"payload",Map.of(refunded?"refund":"dispute",Map.of("entity",entity))));
  billing.razorpayWebhook(raw,sign(raw),"evt_historical");
  assertThat(billing.overview(actor).entries().getFirst().status()).isEqualTo("REVOKED");
  assertThat(entitlementRows.findByUserId(actor).orElseThrow().effectivePlan()).isEqualTo(SubscriptionPlan.FREE);
  assertThat(db.queryForObject("SELECT purchase_id FROM billing_charge WHERE charge_id='pay_older'",UUID.class)).isEqualTo(entry.id());
  assertThat(billing.overview(other).entries()).isEmpty();
 }
 String sign(byte[] bytes)throws Exception{var mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec("01234567890123456789012345678901".getBytes(),"HmacSHA256"));return HexFormat.of().formatHex(mac.doFinal(bytes));}
}
