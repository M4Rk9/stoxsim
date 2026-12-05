package com.stoxsim.billing;

import java.sql.*;
import java.time.*;
import java.util.*;
import com.stoxsim.auth.domain.AppUser;
import com.stoxsim.auth.repository.AppUserRepository;
import com.stoxsim.subscription.domain.*;
import com.stoxsim.subscription.provider.*;
import com.stoxsim.subscription.service.SubscriptionService;
import com.stoxsim.subscription.repository.UserSubscriptionRepository;
import com.stoxsim.account.repository.VirtualAccountRepository;
import com.stoxsim.order.service.SandboxOrderCleanup;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Provider-fetched, ownership-verified purchases are the only source of paid access. */
@Service
public class LiveBillingService {
    public record Entry(UUID id, String provider, String plan, String status, Instant currentPeriodEnd,
        Instant accessUntil, String cancellationStatus, String providerReference, String managementUrl,
        boolean canReopen, boolean canCancel) { }
    public record Overview(boolean enabled, boolean razorpayEnabled, boolean googlePlayEnabled, String keyId,
        List<Entry> entries, String historyCoverage, boolean checkoutBlocked, int razorpayBillingCycles) { }
    public record PlayProduct(String plan,String productId,String basePlanId,int monthlyPricePaise) {}
    public record PlayConfig(boolean enabled,String packageName,String obfuscatedAccountId,List<PlayProduct> products,
        boolean licenseTestMode, boolean restoreEnabled) {}
    private record Row(UUID id, UUID userId, String provider, String plan, String reference, String product,
        Integer agreedAmountPaise, String playBasePlan, String encryptedToken, String status, Instant paidThrough,
        Instant accessUntil, int paidCount, String cancellation, Instant cancelAt, Integer remaining,
        boolean revoked, boolean renewalStopped, Instant createdAt) { }
    private final io.micrometer.core.instrument.Counter reconciliationFailures;
    private final JdbcTemplate db;private final AppUserRepository users;private final BillingConfig config;
    private final RazorpayLiveClient razorpay;private final GooglePlayClient play;private final PurchaseTokenVault vault;
    private final ObjectMapper json;private final TransactionTemplate tx;private final SubscriptionService subscriptions;
    private final UserSubscriptionRepository subscriptionRows;private final VirtualAccountRepository accounts;private final SandboxOrderCleanup cleanup;private final Clock clock;
    public LiveBillingService(JdbcTemplate db,AppUserRepository users,BillingConfig config,RazorpayLiveClient razorpay,GooglePlayClient play,PurchaseTokenVault vault,ObjectMapper json,PlatformTransactionManager manager,SubscriptionService subscriptions,UserSubscriptionRepository subscriptionRows,VirtualAccountRepository accounts,SandboxOrderCleanup cleanup,Clock clock,io.micrometer.core.instrument.MeterRegistry registry){
        reconciliationFailures = registry.counter("stoxsim.billing.reconciliation.failures");
        this.db=db;this.users=users;this.config=config;this.razorpay=razorpay;this.play=play;this.vault=vault;this.json=json;tx=new TransactionTemplate(manager);tx.setTimeout(60);this.subscriptions=subscriptions;this.subscriptionRows=subscriptionRows;this.accounts=accounts;this.cleanup=cleanup;this.clock=clock;}
    private AppUser learner(UUID actor){var user=users.findById(actor).orElseThrow(()->error(HttpStatus.UNAUTHORIZED,"Sign in again"));if(!user.isEmailVerified())throw error(HttpStatus.FORBIDDEN,"Verify your email before purchasing");return user;}
    public Overview overview(UUID actor) {
        var entries = db.query("SELECT * FROM billing_purchase WHERE user_id=? ORDER BY created_at DESC LIMIT 50",
            this::map, actor).stream().map(this::view).toList();
        boolean checkoutBlocked = hasBlockingPurchase(actor, null)
            || subscriptionRows.findByUserId(actor).map(this::hasLegacyAccess).orElse(false);
        return new Overview(config.razorpaySalesEnabled(actor) || config.playSalesEnabled(actor), config.razorpaySalesEnabled(actor),
            config.playSalesEnabled(actor), config.razorpaySalesEnabled(actor) ? config.keyId : null, entries,
            "Observed subscription records only. Verified charge totals are not a complete provider settlement statement.",
            checkoutBlocked, RazorpayLiveClient.BILLING_CYCLES);
    }

    public PlayConfig playConfig(UUID actor){
        boolean licenseTest=config.playLicenseTest.enabled();
        if(!config.playEnabled)return new PlayConfig(false,config.packageName,null,List.of(),licenseTest,false);
        requirePlayTester(learner(actor));
        String reference=tx.execute(s->{requirePlayTester(users.findByIdForUpdate(actor).orElseThrow());return accountReference(actor);});
        return new PlayConfig(config.playSalesEnabled(actor),config.packageName,reference,List.of(new PlayProduct("PLUS",config.plusProduct,config.plusBasePlan,SubscriptionPlan.PLUS.monthlyPricePaise()),new PlayProduct("PRO",config.proProduct,config.proBasePlan,SubscriptionPlan.PRO.monthlyPricePaise())),licenseTest,true);}

    private void requirePlayTester(AppUser user){
        if(config.playLicenseTest.enabled() && (!user.isEmailVerified() || !config.playLicenseTest.allows(user)))
            throw error(HttpStatus.FORBIDDEN,"This account is not approved for Play license testing");
    }
    private String accountReference(UUID actor){db.update("INSERT INTO billing_customer(user_id,account_reference) VALUES (?,?) ON CONFLICT(user_id) DO NOTHING",actor,UUID.randomUUID());return db.queryForObject("SELECT account_reference::text FROM billing_customer WHERE user_id=?",String.class,actor);}
    public Entry create(UUID actor,String plan,UUID key){
        learner(actor);
        if (!config.razorpaySalesEnabled(actor)) throw error(HttpStatus.SERVICE_UNAVAILABLE, "New website subscriptions are unavailable");
        if(!Set.of("PLUS","PRO").contains(plan))throw error(HttpStatus.BAD_REQUEST,"Choose Plus or Pro");
        Row previous=previousCheckout(actor,plan,key);
        if(previous!=null)return view(previous);
        razorpay.validatePlan(plan);
        record Reservation(Row row,boolean fresh) {}
        var reservation=tx.execute(s->{users.findByIdForUpdate(actor).orElseThrow();
            Row prior=previousCheckout(actor,plan,key);
            if(prior!=null)return new Reservation(prior,false);
            noOtherPurchase(actor,null);UUID id=UUID.randomUUID();db.update("INSERT INTO billing_purchase(id,user_id,provider,plan,request_key,provider_product,agreed_amount_paise) VALUES (?,?,'RAZORPAY',?,?,?,?)",id,actor,plan,key,config.razorpayPlan(plan),SubscriptionPlan.valueOf(plan).monthlyPricePaise());accountReference(actor);return new Reservation(row(id),true);});
        if(!reservation.fresh())return view(reservation.row());
        // Persist first: a timeout never triggers an automatic duplicate creation.
        JsonNode created=razorpay.create(plan,reservation.row().id);
        return tx.execute(s -> {
            Row item = lock(reservation.row().id);
            // A signed callback may have attached this checkout before the create response arrived.
            if (item.reference != null || !"CREATING".equals(item.status)) return view(item);
            validateRazorpayIdentity(item, created);
            // Preserve the reference before the separate invoice/status read, which can fail independently.
            db.update("UPDATE billing_purchase SET provider_reference=?,updated_at=now() WHERE id=?",
                created.path("id").asText(), item.id);
            return view(row(item.id));
        });
    }
    private Row previousCheckout(UUID actor,String plan,UUID key){
        var rows=db.query("SELECT * FROM billing_purchase WHERE user_id=? AND request_key=?",this::map,actor,key);
        if(rows.isEmpty())return null;
        Row item=rows.getFirst();
        if(!item.plan.equals(plan)||!item.provider.equals("RAZORPAY"))throw error(HttpStatus.CONFLICT,"Retry key belongs to another purchase");
        return item;
    }
    public Entry verifyCheckout(UUID actor, UUID id, String paymentId, String signature) {
        requireRazorpay();
        return tx.execute(status -> {
            Row purchase = owned(actor, id);
            if (!"RAZORPAY".equals(purchase.provider) || purchase.reference == null)
                throw error(HttpStatus.CONFLICT, "Razorpay checkout is unavailable");
            // Use the subscription bound to the authenticated owner's reservation.
            byte[] message = (paymentId + "|" + purchase.reference).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if (!RazorpaySignature.valid(message, signature, config.keySecret))
                throw error(HttpStatus.BAD_REQUEST, "Checkout signature did not match");
            return refreshLocked(purchase);
        });
    }
    public Entry refresh(UUID actor,UUID id){return tx.execute(s->refreshLocked(owned(actor,id)));}
    public Entry reconcile(UUID actor, UUID id, String reference) {
        learner(actor);
        requireRazorpay();
        return tx.execute(s -> attachRazorpay(owned(actor, id), reference));
    }

    private Entry attachRazorpay(Row item, String reference) {
        if (!"RAZORPAY".equals(item.provider) || (item.reference == null && !"CREATING".equals(item.status))) {
            throw error(HttpStatus.CONFLICT, "This checkout cannot be recovered");
        }
        return applyRazorpay(item, razorpay.fetch(reference));
    }

    public Entry supportRecover(UUID admin, UUID id, String reference) {
        requireAdmin(admin);
        requireRazorpay();
        return tx.execute(s -> {
            Row item = lock(id);
            Entry recovered = attachRazorpay(item, reference);
            recordSupportAction(admin, id, "CHECKOUT_RECOVERED");
            return recovered;
        });
    }

    public Entry supportCloseUncreated(UUID admin, UUID id) {
        requireAdmin(admin);
        requireRazorpay();
        return tx.execute(s -> {
            Row item = lock(id);
            if (!"RAZORPAY".equals(item.provider) || item.reference != null || !"CREATING".equals(item.status)
                || item.createdAt.plus(Duration.ofHours(24)).isAfter(clock.instant())) {
                throw error(HttpStatus.CONFLICT, "Only an unlinked checkout at least 24 hours old can be closed");
            }
            db.update("""
                UPDATE billing_purchase SET status='EXPIRED',renewal_stopped=true,updated_at=now()
                WHERE id=?
                """, id);
            recordSupportAction(admin, id, "UNCREATED_CHECKOUT_CLOSED");
            return view(row(id));
        });
    }

    private void recordSupportAction(UUID actor, UUID purchase, String type) {
        db.update("""
            INSERT INTO billing_event(provider,event_id,purchase_id,event_type,support_actor_id)
            VALUES ('SUPPORT',?,?,?,?)
            """, UUID.randomUUID().toString(), purchase, type, actor);
    }
    public Entry cancel(UUID actor,UUID id){
        requireRazorpay();tx.executeWithoutResult(s->{Row item=owned(actor,id);if(!item.provider.equals("RAZORPAY"))throw error(HttpStatus.CONFLICT,"Manage this subscription in Google Play");if(item.reference==null)throw error(HttpStatus.CONFLICT,"Reconcile the pending checkout before cancellation");
            applyRazorpay(item,razorpay.fetch(item.reference));item=row(id);
            if(!item.cancellation.equals("NONE")||Boolean.TRUE.equals(db.queryForObject("SELECT renewal_stopped FROM billing_purchase WHERE id=?",Boolean.class,id)))return;
            db.update("UPDATE billing_purchase SET cancellation_status='REQUESTED',cancel_at=paid_through,updated_at=now() WHERE id=?",id);});
        return tx.execute(s->{Row item=owned(actor,id);if(!item.cancellation.equals("REQUESTED"))return view(item);
            boolean atEnd=item.cancelAt!=null&&item.cancelAt.isAfter(clock.instant())&&!Integer.valueOf(0).equals(item.remaining);
            JsonNode acknowledged=razorpay.cancel(item.reference,atEnd);validateRazorpayIdentity(item,acknowledged);
            db.update("UPDATE billing_purchase SET cancellation_status='CONFIRMED' WHERE id=?",id);return applyRazorpay(row(id),acknowledged);});}
    public Entry verifyPlay(UUID actor, String token, String product) {
        requirePlay();
        requirePlayTester(learner(actor));
        // Persist the verified token before acknowledgement so callbacks or the worker can retry it.
        UUID id = registerPlay(actor, token, product, null);
        return refresh(actor, id);
    }

    private UUID registerPlay(UUID actor, String token, String product, JsonNode observed) {
        String hash = vault.hash(token);
        return tx.execute(s -> {
            requirePlayTester(users.findByIdForUpdate(actor)
                .filter(AppUser::isEmailVerified)
                .orElseThrow(() -> error(HttpStatus.FORBIDDEN, "An eligible account is required")));
            var found = db.query("SELECT * FROM billing_purchase WHERE token_hash=?", this::map, hash);
            if (!found.isEmpty()) {
                Row existing = found.getFirst();
                if (!existing.userId.equals(actor)) {
                    throw error(HttpStatus.FORBIDDEN, "Purchase belongs to another account or product");
                }
                if (!existing.product.equals(product)) throw error(HttpStatus.CONFLICT, "Purchase product changed");
                return existing.id;
            }
            String plan = product.equals(config.plusProduct) ? "PLUS" : product.equals(config.proProduct) ? "PRO" : null;
            if (plan == null) throw error(HttpStatus.FORBIDDEN, "Purchase belongs to another account or product");
            String basePlan = config.playBasePlan(plan);
            JsonNode remote = observed == null ? play.fetch(token) : observed;
            validatePlay(actor, product, basePlan, remote);
            // Google has already created this agreement. A website checkout may have raced it.
            // Keep both provider records so that both can be managed and reconciled.
            if (hasLegacyAccess(subscriptionRows.findByUserIdForUpdate(actor).orElseThrow())) {
                throw error(HttpStatus.CONFLICT, "Existing subscription requires support reconciliation");
            }
            verifyPlayPredecessor(actor, remote.path("linkedPurchaseToken").asText());
            UUID purchaseId = UUID.randomUUID();
            db.update("""
                INSERT INTO billing_purchase(id,user_id,provider,plan,request_key,provider_product,
                    provider_reference,token_hash,encrypted_token,play_base_plan,status)
                VALUES (?,?,'GOOGLE_PLAY',?,?,?,?,?,?,?,'PENDING')
                """, purchaseId, actor, plan, UUID.randomUUID(), product, "play_"+hash, hash,
                vault.encrypt(token), basePlan);
            return purchaseId;
        });
    }

    private void verifyPlayPredecessor(UUID actor, String linkedToken) {
        if (linkedToken.isBlank()) return;
        var prior = db.query("SELECT * FROM billing_purchase WHERE provider='GOOGLE_PLAY' AND token_hash=?",
            this::map, vault.hash(linkedToken));
        if (prior.isEmpty() || !prior.getFirst().userId.equals(actor))
            throw error(HttpStatus.CONFLICT, "Linked subscription requires support reconciliation");
        Row predecessor = prior.getFirst();
        if (!predecessor.renewalStopped || !terminal(predecessor.status)
                || (predecessor.accessUntil != null && predecessor.accessUntil.isAfter(clock.instant()))) {
            // Google may deliver the replacement before the predecessor's expiry notification.
            refreshPlay(predecessor, linkedToken);
            predecessor = row(predecessor.id);
            if (!predecessor.renewalStopped || !terminal(predecessor.status)
                    || (predecessor.accessUntil != null && predecessor.accessUntil.isAfter(clock.instant())))
                throw error(HttpStatus.CONFLICT, "Linked agreement has not ended at Google Play");
        }
    }

    private String validatePlay(UUID actor,String product,String expectedBasePlan,JsonNode remote){
        if(!remote.path("externalAccountIdentifiers").path("obfuscatedExternalAccountId").asText().equals(accountReference(actor)))throw error(HttpStatus.FORBIDDEN,"Purchase belongs to another account or product");
        if(config.playLicenseTest.enabled()){
            if(!remote.path("testPurchase").isObject())
                throw error(HttpStatus.CONFLICT,"Only Google Play license-test purchases are accepted here");
        }else if(remote.has("testPurchase")){
            throw error(HttpStatus.CONFLICT,"License test purchases cannot grant production entitlements");
        }
        JsonNode lines=remote.path("lineItems");if(!lines.isArray()||lines.size()!=1)throw error(HttpStatus.CONFLICT,"Purchase must contain one supported subscription");
        JsonNode line=lines.get(0);String actualBasePlan=line.path("offerDetails").path("basePlanId").asText();
        if(!line.path("productId").asText().equals(product)||!BillingConfig.basePlan(actualBasePlan)||(expectedBasePlan!=null&&!expectedBasePlan.equals(actualBasePlan))||!line.path("autoRenewingPlan").isObject()||line.path("autoRenewingPlan").has("installmentDetails"))throw error(HttpStatus.CONFLICT,"Purchase does not match the server catalog");return actualBasePlan;}
    private Entry applyPlay(Row item,JsonNode remote){
        String basePlan=validatePlay(item.userId,item.product,item.playBasePlan,remote);
        if(item.playBasePlan==null)db.update("UPDATE billing_purchase SET play_base_plan=? WHERE id=?",basePlan,item.id);
        JsonNode line=remote.path("lineItems").get(0);Instant end=parseInstant(line.path("expiryTime").asText());String state=remote.path("subscriptionState").asText();
        String status=switch(state){case "SUBSCRIPTION_STATE_ACTIVE"->"ACTIVE";case "SUBSCRIPTION_STATE_IN_GRACE_PERIOD"->"GRACE";case "SUBSCRIPTION_STATE_CANCELED"->"ENDING";case "SUBSCRIPTION_STATE_EXPIRED","SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED"->"EXPIRED";case "SUBSCRIPTION_STATE_PENDING"->"PENDING";case "SUBSCRIPTION_STATE_PAUSED","SUBSCRIPTION_STATE_ON_HOLD"->"PAST_DUE";default->throw error(HttpStatus.BAD_GATEWAY,"Unknown subscription state");};
        boolean acknowledged=remote.path("acknowledgementState").asText().equals("ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED");Instant access=null;
        if(Set.of("ACTIVE","GRACE","ENDING").contains(status)&&acknowledged&&end!=null&&end.isAfter(clock.instant()))access=end;
        if(access==null&&Set.of("ACTIVE","GRACE","ENDING").contains(status))status=end!=null&&!end.isAfter(clock.instant())?"EXPIRED":"PENDING";
        boolean voided=play.wasVoided(vault.decrypt(item.encryptedToken),line.path("latestSuccessfulOrderId").asText());
        if(voided)db.update("UPDATE billing_purchase SET revoked=true WHERE id=?",item.id);
        if(item.revoked||voided){status="REVOKED";access=null;}
        Instant paid=state.equals("SUBSCRIPTION_STATE_IN_GRACE_PERIOD")?item.paidThrough:(acknowledged?end:item.paidThrough);
        boolean stopped=Set.of("SUBSCRIPTION_STATE_CANCELED","SUBSCRIPTION_STATE_EXPIRED","SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED").contains(state);
        // Play can restart a canceled subscription before expiry. A previous cancellation
        // acknowledgment must never survive authoritative resumed renewal.
        db.update("UPDATE billing_purchase SET status=?,paid_through=?,access_until=?,cancellation_status=?,renewal_stopped=?,updated_at=now() WHERE id=?",status,ts(paid),ts(access),state.equals("SUBSCRIPTION_STATE_CANCELED")?"CONFIRMED":"NONE",stopped,item.id);
        project(item.id);return view(row(item.id));}
    private int agreedRazorpayAmount(Row item) {
        if (item.agreedAmountPaise != null) return item.agreedAmountPaise;
        // A checkout created by a rollback version still has the old catalog.
        return "PLUS".equals(item.plan) ? 9900 : 19900;
    }
    private void validateRazorpayIdentity(Row item,JsonNode remote){String reference=remote.path("id").asText();
        if(!reference.matches("sub_[A-Za-z0-9]+")||(item.reference!=null&&!item.reference.equals(reference))||!remote.path("plan_id").asText().equals(item.product)||remote.path("quantity").asInt()!=1||!remote.path("notes").path("stoxsim_billing_reference").asText().equals(item.id.toString()))throw error(HttpStatus.BAD_GATEWAY,"Provider subscription does not match checkout");}
    private Entry applyRazorpay(Row item,JsonNode remote){
        requireRazorpay();validateRazorpayIdentity(item,remote);String reference=remote.path("id").asText(),state=remote.path("status").asText();
        if(!Set.of("created","authenticated","active","pending","halted","paused","cancelled","completed","expired").contains(state))throw error(HttpStatus.BAD_GATEWAY,"Unknown subscription state");
        Instant end=epoch(remote.path("current_end").asLong(0));int paidCount=remote.path("paid_count").asInt(0);String capturedId=latestCapturedCharge(item,reference);boolean captured=capturedId!=null;Instant paid=item.paidThrough;
        boolean ended=Set.of("cancelled","completed","expired").contains(state);
        boolean advance = (state.equals("active") || ended) && captured && end != null
            && (paid == null || end.isAfter(paid)) && paidCount > item.paidCount
            && db.update("UPDATE billing_charge SET period_applied=true WHERE provider='RAZORPAY' AND purchase_id=? AND charge_id=? AND NOT period_applied",
                item.id, capturedId) == 1;
        if (advance) paid=end;
        String cancellation=item.cancellation;if(cancellation.equals("REQUESTED")&&ended)cancellation="CONFIRMED";
        String status=switch(state){case "active"->"ACTIVE";case "pending"->"GRACE";case "created","authenticated"->"PENDING";case "cancelled","completed","expired"->"CANCELED";default->"PAST_DUE";};
        Instant access=null;if(paid!=null&&state.equals("active")&&captured)access=paid;if(paid!=null&&state.equals("pending")&&captured)access=paid.plus(Duration.ofHours(72));
        if (captured && paid!=null && (ended || cancellation.equals("CONFIRMED"))) {
            access=item.cancelAt!=null && item.cancelAt.isBefore(paid) ? item.cancelAt : paid;
            status="ENDING";
        }
        if(Boolean.TRUE.equals(db.queryForObject("SELECT revoked FROM billing_purchase WHERE id=?",Boolean.class,item.id))){access=null;status="REVOKED";}
        if(access!=null&&!access.isAfter(clock.instant())){access=null;status="EXPIRED";}
        boolean stopped=cancellation.equals("CONFIRMED")||ended;
        db.update("UPDATE billing_purchase SET provider_reference=?,status=?,paid_through=?,access_until=?,verified_paid_count=?,cancellation_status=?,remaining_cycles=?,renewal_stopped=?,updated_at=now() WHERE id=?",reference,status,ts(paid),ts(access),advance?paidCount:item.paidCount,cancellation,remote.path("remaining_count").isInt()?remote.path("remaining_count").asInt():null,stopped,item.id);
        project(item.id);return view(row(item.id));}
    /** Charge coverage is explicitly limited to invoices observed by this bounded reconciliation. */
    private String latestCapturedCharge(Row item,String reference){
        JsonNode invoices=razorpay.invoices(reference).path("items");if(!invoices.isArray()||invoices.size()>100)throw error(HttpStatus.BAD_GATEWAY,"Invalid invoice response");JsonNode latest=null;
        for(JsonNode invoice:invoices){if(!invoice.path("subscription_id").asText().equals(reference))throw error(HttpStatus.BAD_GATEWAY,"Invoice ownership mismatch");if(!invoice.path("status").asText().equals("paid"))continue;if(latest==null||invoice.path("paid_at").asLong()>latest.path("paid_at").asLong())latest=invoice;}
        if(latest==null)return null;
        String paymentId=latest.path("payment_id").asText();
        return verifyCharge(item,reference,latest,razorpay.payment(paymentId)) ? paymentId : null;}
    private boolean verifyCharge(Row item,String reference,JsonNode latest,JsonNode payment){
        String paymentId=latest.path("payment_id").asText();
        if(!latest.path("subscription_id").asText().equals(reference)||!latest.path("status").asText().equals("paid"))throw error(HttpStatus.BAD_GATEWAY,"Invoice ownership mismatch");
        if(!payment.path("id").asText().equals(paymentId)||!payment.path("invoice_id").asText().equals(latest.path("id").asText())||!payment.path("currency").asText().equals("INR")||payment.path("amount").asLong()!=agreedRazorpayAmount(item))throw error(HttpStatus.BAD_GATEWAY,"Payment does not match catalog invoice");
        long amount=payment.path("amount").asLong(),refunded=payment.path("amount_refunded").asLong(0);if(refunded<0||refunded>amount)throw error(HttpStatus.BAD_GATEWAY,"Invalid refund amount");String state=payment.path("status").asText();
        db.update("INSERT INTO billing_charge(provider,charge_id,purchase_id,amount_minor,refunded_minor,currency,status,paid_at) VALUES ('RAZORPAY',?,?,?,?,?,?,?) ON CONFLICT(provider,charge_id) DO UPDATE SET refunded_minor=excluded.refunded_minor,status=excluded.status,updated_at=now()",paymentId,item.id,amount,refunded,"INR",state,ts(epoch(latest.path("paid_at").asLong(0))));
        if(refunded>0||state.equals("refunded"))db.update("UPDATE billing_purchase SET revoked=true WHERE id=?",item.id);return state.equals("captured")&&refunded==0;}
    private void project(UUID id){
        Row changed = row(id);
        var current = subscriptionRows.findByUserIdForUpdate(changed.userId).orElseThrow();
        // The account lock serializes both providers. Prefer the highest verified tier, then
        // the longest deadline. A late expiration or refund cannot clear another paid period.
        var valid = db.query("""
            SELECT * FROM billing_purchase
            WHERE user_id=? AND NOT revoked AND access_until>?
            ORDER BY CASE plan WHEN 'PRO' THEN 0 ELSE 1 END, access_until DESC, id LIMIT 1
            """, this::map, changed.userId, ts(clock.instant()));
        boolean active = !valid.isEmpty();
        if (!active && !Objects.equals(current.getProviderSubscriptionReference(), changed.id.toString())
                && current.getBillingProvider() != null && !current.isTestBilling()) return;
        Row item = active ? valid.getFirst() : changed;
        Instant until = active ? item.accessUntil : null;
        String entitlementProvider = config.playLicenseTest.enabled() && "GOOGLE_PLAY".equals(item.provider)
            ? UserSubscription.PLAY_LICENSE_TEST_PROVIDER : item.provider;
        subscriptions.applyProviderUpdate(new BillingSubscriptionUpdate(item.userId,SubscriptionPlan.valueOf(item.plan),active?SubscriptionStatus.ACTIVE:(terminal(item.status)?SubscriptionStatus.CANCELED:SubscriptionStatus.PAST_DUE),entitlementProvider,accountReference(item.userId),item.id.toString(),item.paidThrough));
        current.setBillingAccessUntil(until);
        for(UUID accountId:accounts.findSandboxesByUserId(item.userId).stream().map(a->a.getId()).sorted().toList()){
            var account=accounts.findByIdForUpdate(accountId).orElseThrow();
            if(active&&account.getSandboxPlan()==SubscriptionPlan.valueOf(item.plan)){account.setTestTradingUntil(null);account.setBillingAccessUntil(until);account.activate();}
            else{account.deactivate();cleanup.cancelOpenForAccount(account);}}
    }
    private Entry refreshLocked(Row item){
        if(item.provider.equals("RAZORPAY")){
            requireRazorpay();
            if(item.reference==null)throw error(HttpStatus.CONFLICT,"Checkout requires provider reconciliation");
            return applyRazorpay(item,razorpay.fetch(item.reference));
        }
        requirePlay();
        return refreshPlay(item,vault.decrypt(item.encryptedToken));
    }

    private Entry refreshPlay(Row item,String token){
        JsonNode remote=play.fetch(token);
        if(!item.revoked && "ACKNOWLEDGEMENT_STATE_PENDING".equals(remote.path("acknowledgementState").asText())
            && Set.of("SUBSCRIPTION_STATE_ACTIVE","SUBSCRIPTION_STATE_IN_GRACE_PERIOD","SUBSCRIPTION_STATE_CANCELED")
                .contains(remote.path("subscriptionState").asText())){
            validatePlay(item.userId,item.product,item.playBasePlan,remote);
            Instant expiry=parseInstant(remote.path("lineItems").get(0).path("expiryTime").asText());
            if(expiry!=null && expiry.isAfter(clock.instant())){
                play.acknowledge(item.product,token);
                remote=play.fetch(token);
            }
        }
        return applyPlay(item,remote);
    }
    private boolean hasBlockingPurchase(UUID actor, UUID except) {
        return Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM billing_purchase WHERE user_id=? AND (?::uuid IS NULL OR id<>?)
                AND (status NOT IN ('CANCELED','EXPIRED','REVOKED') OR access_until>now() OR renewal_stopped=false))
            """, Boolean.class, actor, except, except));
    }

    private boolean hasLegacyAccess(UserSubscription current) {
        return current.getBillingProvider()!=null && !current.usesProviderDeadline()
            && current.effectivePlan()!=SubscriptionPlan.FREE;
    }

    private void noOtherPurchase(UUID actor, UUID except) {
        if (hasBlockingPurchase(actor, except)) {
            throw error(HttpStatus.CONFLICT, "Manage the existing subscription before starting another purchase");
        }
        if (hasLegacyAccess(subscriptionRows.findByUserIdForUpdate(actor).orElseThrow())) {
            throw error(HttpStatus.CONFLICT, "Existing subscription must end before purchasing");
        }
    }
    public void reconcileDue(){
        var ids=db.query("SELECT id FROM billing_purchase WHERE renewal_stopped=false OR access_until IS NOT NULL ORDER BY updated_at LIMIT 20",(rs,n)->rs.getObject(1,UUID.class));
        for(UUID id:ids)try{tx.executeWithoutResult(s->refreshLocked(lock(id)));}catch(RuntimeException ex){
            reconciliationFailures.increment();
            try{tx.executeWithoutResult(s->{Row item=lock(id);if(item.accessUntil!=null&&!item.accessUntil.isAfter(clock.instant())){db.update("UPDATE billing_purchase SET access_until=NULL,status='EXPIRED' WHERE id=?",id);project(id);}db.update("UPDATE billing_purchase SET updated_at=now() WHERE id=?",id);});}
            catch(RuntimeException ignored){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Billing reconciliation requires review for local reference {}",id);}}}
    public void razorpayWebhook(byte[] raw,String signature,String eventId){
        requireRazorpay();if(!RazorpaySignature.valid(raw,signature,config.webhookSecret))throw error(HttpStatus.UNAUTHORIZED,"Invalid webhook signature");requireEventId(eventId);JsonNode event=parseJson(raw);String type=event.path("event").asText();UUID id=null;JsonNode recoveredInvoice=null,recoveredPayment=null;
        String reference=event.path("payload").path("subscription").path("entity").path("id").asText();
        if(type.startsWith("subscription.")){
            var found=db.query("SELECT id FROM billing_purchase WHERE provider='RAZORPAY' AND provider_reference=?",(rs,n)->rs.getObject(1,UUID.class),reference);if(!found.isEmpty())id=found.getFirst();
            else try{UUID proposed=UUID.fromString(event.path("payload").path("subscription").path("entity").path("notes").path("stoxsim_billing_reference").asText());if(db.queryForObject("SELECT count(*) FROM billing_purchase WHERE id=? AND provider='RAZORPAY'",Integer.class,proposed)>0)id=proposed;}catch(IllegalArgumentException ignored){}
        }else if(type.equals("refund.processed")||type.startsWith("payment.dispute.")){
            String payment=event.path("payload").path(type.equals("refund.processed")?"refund":"dispute").path("entity").path("payment_id").asText();var found=db.query("SELECT purchase_id FROM billing_charge WHERE provider='RAZORPAY' AND charge_id=?",(rs,n)->rs.getObject(1,UUID.class),payment);if(!found.isEmpty())id=found.getFirst();
            else {
                // A webhook may refer to an earlier cycle that bounded polling never observed.
                // Resolve its payment -> invoice -> locally owned subscription using provider reads.
                recoveredPayment=razorpay.payment(payment);
                recoveredInvoice=razorpay.invoice(recoveredPayment.path("invoice_id").asText());
                if(!recoveredPayment.path("id").asText().equals(payment)
                    ||!recoveredInvoice.path("id").asText().equals(recoveredPayment.path("invoice_id").asText())
                    ||!recoveredInvoice.path("payment_id").asText().equals(payment))throw error(HttpStatus.BAD_GATEWAY,"Payment invoice mismatch");
                var purchases=db.query("SELECT id FROM billing_purchase WHERE provider='RAZORPAY' AND provider_reference=?",(rs,n)->rs.getObject(1,UUID.class),recoveredInvoice.path("subscription_id").asText());
                if(!purchases.isEmpty())id=purchases.getFirst();
            }
        }else return;
        if(id==null)return;UUID target=id;JsonNode historicalInvoice=recoveredInvoice,historicalPayment=recoveredPayment;
        tx.executeWithoutResult(s->{Row item=lock(target);if(seen("RAZORPAY",eventId))return;
            if (item.reference==null && !"CREATING".equals(item.status)) {
                throw error(HttpStatus.CONFLICT, "Closed checkout requires support review");
            }
            if(historicalInvoice!=null)verifyCharge(item,item.reference,historicalInvoice,historicalPayment);
            if(type.equals("refund.processed")){
                String paymentId=event.path("payload").path("refund").path("entity").path("payment_id").asText();JsonNode payment=razorpay.payment(paymentId);long refunded=payment.path("amount_refunded").asLong();
                Long amount=db.queryForObject("SELECT amount_minor FROM billing_charge WHERE provider='RAZORPAY' AND charge_id=? AND purchase_id=?",Long.class,paymentId,target);
                if(!payment.path("id").asText().equals(paymentId)||amount==null||refunded<=0||refunded>amount)throw error(HttpStatus.BAD_GATEWAY,"Refund not confirmed by provider");
                db.update("UPDATE billing_charge SET refunded_minor=?,status=?,updated_at=now() WHERE provider='RAZORPAY' AND charge_id=?",refunded,payment.path("status").asText(),paymentId);db.update("UPDATE billing_purchase SET revoked=true WHERE id=?",target);
            }
            if(type.startsWith("payment.dispute.")){
                JsonNode claim=event.path("payload").path("dispute").path("entity"),dispute=razorpay.dispute(claim.path("id").asText());
                if(!dispute.path("id").asText().equals(claim.path("id").asText())||!dispute.path("payment_id").asText().equals(claim.path("payment_id").asText()))throw error(HttpStatus.BAD_GATEWAY,"Dispute not confirmed by provider");
                if(!dispute.path("status").asText().equals("won"))db.update("UPDATE billing_purchase SET revoked=true WHERE id=?",target);
            }
            applyRazorpay(row(target),razorpay.fetch(item.reference==null?reference:item.reference));recordEvent("RAZORPAY",eventId,target,type);
        });}
    public void playNotification(byte[] raw) {
        requirePlay();
        JsonNode message = parseJson(raw).path("message");
        String eventId = message.path("messageId").asText();
        requireEventId(eventId);
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(message.path("data").asText());
        } catch (IllegalArgumentException ex) {
            throw error(HttpStatus.BAD_REQUEST, "Invalid notification data");
        }
        if (decoded.length > 65536) throw error(HttpStatus.PAYLOAD_TOO_LARGE, "Notification too large");
        JsonNode event = parseJson(decoded);
        if (!event.path("packageName").asText().equals(config.packageName)) {
            throw error(HttpStatus.BAD_REQUEST, "Wrong application notification");
        }
        boolean voided = event.has("voidedPurchaseNotification");
        var notification = event.path(voided ? "voidedPurchaseNotification" : "subscriptionNotification");
        if (!notification.isObject() || (voided && notification.path("productType").asInt() != 1)) return;
        String token = notification.path("purchaseToken").asText();
        if (token.isBlank() || token.length() > 4096) throw error(HttpStatus.BAD_REQUEST, "Invalid purchase reference");
        if (seen("GOOGLE_PLAY", eventId)) return;
        var found = db.query("SELECT id FROM billing_purchase WHERE provider='GOOGLE_PLAY' AND token_hash=?",
            (rs, n) -> rs.getObject(1, UUID.class), vault.hash(token));
        // Initial purchase notification can arrive before the phone submits the token.
        // Only an authoritative v2 resource can establish which StoxSim account owns it.
        UUID id = found.isEmpty() ? registerPlayNotification(token, voided) : found.getFirst();
        if (id == null) return;
        tx.executeWithoutResult(s -> {
            Row item = lock(id);
            if (seen("GOOGLE_PLAY", eventId)) return;
            if (voided) {
                if (!play.wasVoided(token, notification.path("orderId").asText())) {
                    throw error(HttpStatus.BAD_GATEWAY, "Voided payment not yet confirmed by Google Play");
                }
                db.update("UPDATE billing_purchase SET revoked=true WHERE id=?", id);
                item = row(id);
            }
            refreshPlay(item, token);
            recordEvent("GOOGLE_PLAY", eventId, id, voided ? "voided-purchase" : "subscription");
        });
    }

    private UUID registerPlayNotification(String token, boolean voided) {
        if (voided) return null; // No benefits were granted for an unregistered voided purchase.
        JsonNode remote = play.fetch(token);
        if (!Set.of("SUBSCRIPTION_STATE_ACTIVE", "SUBSCRIPTION_STATE_PENDING",
            "SUBSCRIPTION_STATE_IN_GRACE_PERIOD", "SUBSCRIPTION_STATE_CANCELED").contains(
                remote.path("subscriptionState").asText())) return null;
        var lines = remote.path("lineItems");
        if (!lines.isArray() || lines.size()!=1) return null;
        String product = lines.get(0).path("productId").asText();
        if (!product.equals(config.plusProduct) && !product.equals(config.proProduct)) return null;
        UUID account;
        try {
            account = UUID.fromString(remote.path("externalAccountIdentifiers").path("obfuscatedExternalAccountId").asText());
        } catch (IllegalArgumentException ex) {
            return null;
        }
        var owners = db.query("SELECT user_id FROM billing_customer WHERE account_reference=?",
            (rs, n) -> rs.getObject(1, UUID.class), account);
        return owners.isEmpty() ? null : registerPlay(owners.getFirst(), token, product, remote);
    }

    private void requireAdmin(UUID actor) {
        if (users.findById(actor).filter(user -> user.isPlatformAdmin() && user.isEmailVerified()).isEmpty()) {
            throw error(HttpStatus.FORBIDDEN, "Verified administrator required");
        }
    }

    public Map<String,Object> revenue(UUID actor){requireAdmin(actor);
        Map<String,Object> result=new LinkedHashMap<>();result.put("observedAt",clock.instant());result.put("currency","INR");result.put("activeSubscriptions",db.queryForObject("SELECT count(*) FROM billing_purchase WHERE access_until>now()",Long.class));
        result.put("razorpayCapturedMinor",db.queryForObject("SELECT coalesce(sum(amount_minor),0) FROM billing_charge WHERE provider='RAZORPAY' AND currency='INR' AND status IN ('captured','refunded')",Long.class));
        result.put("razorpayRefundedMinor",db.queryForObject("SELECT coalesce(sum(refunded_minor),0) FROM billing_charge WHERE provider='RAZORPAY' AND currency='INR'",Long.class));
        result.put("failedRenewals",db.queryForObject("SELECT count(*) FROM billing_purchase WHERE status IN ('GRACE','PAST_DUE')",Long.class));result.put("cancellations",db.queryForObject("SELECT count(*) FROM billing_purchase WHERE cancellation_status='CONFIRMED'",Long.class));
        result.put("notice","Observed verified charges only. Missing historic cycles, Play settlement revenue, taxes and fees are not inferred from entitlements.");return result;}
    private Row owned(UUID actor,UUID id){if(db.queryForObject("SELECT count(*) FROM billing_purchase WHERE id=? AND user_id=?",Integer.class,id,actor)==0)throw error(HttpStatus.NOT_FOUND,"Purchase not found");return lock(id);}
    private Row lock(UUID id){Row item=row(id);users.findByIdForUpdate(item.userId).orElseThrow();return db.query("SELECT * FROM billing_purchase WHERE id=? FOR UPDATE",this::map,id).getFirst();}
    private Row row(UUID id){return db.query("SELECT * FROM billing_purchase WHERE id=?",this::map,id).stream().findFirst().orElseThrow(()->error(HttpStatus.NOT_FOUND,"Purchase not found"));}
    private Row map(ResultSet r,int index)throws SQLException{return new Row(r.getObject("id",UUID.class),r.getObject("user_id",UUID.class),r.getString("provider"),r.getString("plan"),r.getString("provider_reference"),r.getString("provider_product"),r.getObject("agreed_amount_paise",Integer.class),r.getString("play_base_plan"),r.getString("encrypted_token"),r.getString("status"),instant(r.getTimestamp("paid_through")),instant(r.getTimestamp("access_until")),r.getInt("verified_paid_count"),r.getString("cancellation_status"),instant(r.getTimestamp("cancel_at")),r.getObject("remaining_cycles",Integer.class),r.getBoolean("revoked"),r.getBoolean("renewal_stopped"),instant(r.getTimestamp("created_at")));}
    private Entry view(Row row) {
        boolean web = "RAZORPAY".equals(row.provider);
        boolean canCancel = web && config.razorpayEnabled && row.reference!=null && !row.renewalStopped;
        boolean canReopen = config.razorpaySalesEnabled(row.userId) && canCancel && "NONE".equals(row.cancellation)
            && ("PENDING".equals(row.status) || "CREATING".equals(row.status));
        return new Entry(row.id, row.provider, row.plan, row.status, row.paidThrough, row.accessUntil,
            row.cancellation, web ? row.reference : null, web ? null
                : "https://play.google.com/store/account/subscriptions?package="+config.packageName+"&sku="+row.product,
            canReopen, canCancel);
    }
    private JsonNode parseJson(byte[] raw){try{JsonNode value=json.readTree(raw);if(value==null||!value.isObject())throw new IllegalArgumentException();return value;}catch(RuntimeException ex){throw error(HttpStatus.BAD_REQUEST,"Invalid provider notification");}}
    private void requireEventId(String id){if(id==null||!id.matches("[A-Za-z0-9_-]{1,160}"))throw error(HttpStatus.BAD_REQUEST,"Invalid event ID");}
    private boolean seen(String provider,String id){return db.queryForObject("SELECT count(*) FROM billing_event WHERE provider=? AND event_id=?",Integer.class,provider,id)>0;}
    private void recordEvent(String provider,String id,UUID purchase,String type){db.update("INSERT INTO billing_event(provider,event_id,purchase_id,event_type) VALUES (?,?,?,?) ON CONFLICT DO NOTHING",provider,id,purchase,type.length()>80?type.substring(0,80):type);}
    private Instant parseInstant(String value){try{return value.isBlank()?null:Instant.parse(value);}catch(RuntimeException ex){throw error(HttpStatus.BAD_GATEWAY,"Invalid provider period");}}
    private Instant epoch(long value){return value>0?Instant.ofEpochSecond(value):null;}private Instant instant(Timestamp v){return v==null?null:v.toInstant();}private Timestamp ts(Instant v){return v==null?null:Timestamp.from(v);}
    private boolean terminal(String status){return Set.of("CANCELED","EXPIRED","REVOKED").contains(status);}private void requireRazorpay(){if(!config.razorpayEnabled)throw error(HttpStatus.SERVICE_UNAVAILABLE,"Website billing is disabled");}private void requirePlay(){if(!config.playEnabled)throw error(HttpStatus.SERVICE_UNAVAILABLE,"Play billing is disabled");}
    private ResponseStatusException error(HttpStatus status,String message){return new ResponseStatusException(status,message);}
}
