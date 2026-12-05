package com.stoxsim.billing;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.stoxsim.auth.domain.AppUser;
import com.stoxsim.auth.repository.AppUserRepository;
import com.stoxsim.subscription.domain.UserSubscription;
import com.stoxsim.subscription.provider.RazorpaySignature;
import com.stoxsim.subscription.repository.UserSubscriptionRepository;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.JsonNode;

@Service
public class RazorpayMembershipService {
    public static final int AMOUNT_PAISE = 4900;
    public static final int ACCESS_DAYS = 30;

    public record Overview(
        boolean enabled,
        boolean emailVerified,
        String keyId,
        int amountPaise,
        Instant accessUntil,
        String pendingOrderId
    ) { }
    public record Order(String orderId, int amount, String currency) { }
    public record Verified(Instant accessUntil) { }

    private record Purchase(
        UUID id,
        String providerOrderId,
        String providerPaymentId,
        int amountPaise,
        String currency,
        String status,
        Instant accessUntil
    ) { }

    private final JdbcTemplate db;
    private final AppUserRepository users;
    private final UserSubscriptionRepository subscriptions;
    private final RazorpayMembershipConfig config;
    private final RazorpayMembershipClient provider;
    private final TransactionTemplate tx;
    private final Clock clock;

    public RazorpayMembershipService(
        JdbcTemplate db,
        AppUserRepository users,
        UserSubscriptionRepository subscriptions,
        RazorpayMembershipConfig config,
        RazorpayMembershipClient provider,
        PlatformTransactionManager manager,
        Clock clock
    ) {
        this.db = db;
        this.users = users;
        this.subscriptions = subscriptions;
        this.config = config;
        this.provider = provider;
        this.clock = clock;
        this.tx = new TransactionTemplate(manager);
        this.tx.setTimeout(30);
    }

    public Overview overview(UUID actor) {
        AppUser user = users.findById(actor)
            .orElseThrow(() -> error(HttpStatus.UNAUTHORIZED, "Sign in again"));
        boolean available = config.enabled && user.isPlatformAdmin() && user.isEmailVerified();
        if (!available) {
            return new Overview(false, user.isEmailVerified(), null, AMOUNT_PAISE, null, null);
        }
        Instant accessUntil = subscriptions.findByUserId(actor).map(UserSubscription::getMembershipAccessUntil).orElse(null);
        List<String> pending = db.query(
            "SELECT provider_order_id FROM razorpay_membership_order WHERE user_id=? AND status='CREATED' ORDER BY created_at LIMIT 1",
            (rs, row) -> rs.getString(1),
            actor
        );
        return new Overview(
            true,
            user.isEmailVerified(),
            config.keyId,
            AMOUNT_PAISE,
            accessUntil,
            pending.isEmpty() ? null : pending.getFirst()
        );
    }

    public Order createOrder(UUID actor, UUID requestKey) {
        requireEnabled();
        if (requestKey == null) throw error(HttpStatus.BAD_REQUEST, "A checkout request key is required");
        return tx.execute(status -> {
            AppUser user = users.findByIdForUpdate(actor)
                .orElseThrow(() -> error(HttpStatus.UNAUTHORIZED, "Sign in again"));
            requireTester(user);

            List<Purchase> previous = db.query(
                "SELECT * FROM razorpay_membership_order WHERE user_id=? AND request_key=?",
                this::mapPurchase,
                actor,
                requestKey
            );
            if (!previous.isEmpty()) {
                Purchase purchase = previous.getFirst();
                if (!purchase.status().equals("CREATED")) {
                    throw error(HttpStatus.CONFLICT, "This checkout has already been completed");
                }
                return toOrder(purchase);
            }

            List<Purchase> pending = db.query(
                "SELECT * FROM razorpay_membership_order WHERE user_id=? AND status='CREATED' ORDER BY created_at LIMIT 1",
                this::mapPurchase,
                actor
            );
            if (!pending.isEmpty()) return toOrder(pending.getFirst());

            UUID reference = UUID.randomUUID();
            JsonNode created = provider.createOrder(reference, AMOUNT_PAISE);
            String orderId = created.path("id").asText();
            if (!orderId.matches("order_[A-Za-z0-9]+")
                || created.path("amount").asInt(-1) != AMOUNT_PAISE
                || !created.path("currency").asText().equals("INR")
                || !created.path("receipt").asText().equals(reference.toString())) {
                throw BillingHttp.unavailable();
            }
            db.update("""
                INSERT INTO razorpay_membership_order
                    (id,user_id,request_key,provider_order_id,amount_paise,currency,status)
                VALUES (?,?,?,?,?,'INR','CREATED')
                """, reference, actor, requestKey, orderId, AMOUNT_PAISE);
            return new Order(orderId, AMOUNT_PAISE, "INR");
        });
    }

    public Verified verify(
        UUID actor,
        String orderId,
        String paymentId,
        String signature
    ) {
        requireEnabled();
        requireTester(actor);
        if (orderId == null || paymentId == null || signature == null
            || !orderId.matches("order_[A-Za-z0-9]+")
            || !paymentId.matches("pay_[A-Za-z0-9]+")) {
            throw error(HttpStatus.BAD_REQUEST, "Payment details are missing or invalid");
        }

        List<Purchase> owned = db.query(
            "SELECT * FROM razorpay_membership_order WHERE user_id=? AND provider_order_id=?",
            this::mapPurchase,
            actor,
            orderId
        );
        if (owned.isEmpty()) throw error(HttpStatus.BAD_REQUEST, "Payment could not be verified");
        Purchase purchase = owned.getFirst();
        if (!RazorpaySignature.validPayment(orderId, paymentId, signature, config.keySecret)) {
            throw error(HttpStatus.BAD_REQUEST, "Payment signature did not match");
        }
        if (purchase.status().equals("PAID")) {
            if (!paymentId.equals(purchase.providerPaymentId())) {
                throw error(HttpStatus.BAD_REQUEST, "Payment could not be verified");
            }
            return new Verified(purchase.accessUntil());
        }

        JsonNode providerOrder = provider.order(orderId);
        JsonNode providerPayment = provider.payment(paymentId);
        if (!validProviderPayment(purchase, providerOrder, providerPayment, paymentId, orderId)) {
            throw error(HttpStatus.BAD_REQUEST, "Payment could not be verified");
        }

        return tx.execute(status -> {
            AppUser user = users.findByIdForUpdate(actor)
                .orElseThrow(() -> error(HttpStatus.UNAUTHORIZED, "Sign in again"));
            requireTester(user);
            Purchase current = db.query(
                "SELECT * FROM razorpay_membership_order WHERE id=? FOR UPDATE",
                this::mapPurchase,
                purchase.id()
            ).stream().findFirst().orElseThrow(() -> error(HttpStatus.BAD_REQUEST, "Payment could not be verified"));
            if (current.status().equals("PAID")) {
                if (!paymentId.equals(current.providerPaymentId())) {
                    throw error(HttpStatus.BAD_REQUEST, "Payment could not be verified");
                }
                return new Verified(current.accessUntil());
            }

            UserSubscription subscription = subscriptions.findByUserIdForUpdate(actor)
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Subscription state not found"));
            Instant now = clock.instant();
            Instant currentAccess = subscription.getMembershipAccessUntil();
            Instant start = currentAccess != null && currentAccess.isAfter(now) ? currentAccess : now;
            Instant accessUntil = start.plus(Duration.ofDays(ACCESS_DAYS));
            int updated = db.update("""
                UPDATE razorpay_membership_order
                SET status='PAID',provider_payment_id=?,access_until=?,paid_at=?,updated_at=?
                WHERE id=? AND status='CREATED'
                """, paymentId, accessUntil, now, now, current.id());
            if (updated != 1) throw error(HttpStatus.CONFLICT, "Payment status changed; reload billing");
            subscription.grantMembershipAccessUntil(accessUntil, now);
            return new Verified(accessUntil);
        });
    }

    private boolean validProviderPayment(
        Purchase purchase,
        JsonNode order,
        JsonNode payment,
        String paymentId,
        String orderId
    ) {
        return purchase.status().equals("CREATED")
            && purchase.amountPaise() == AMOUNT_PAISE
            && purchase.currency().equals("INR")
            && order.path("id").asText().equals(orderId)
            && order.path("receipt").asText().equals(purchase.id().toString())
            && order.path("notes").path("stoxsim_membership_reference").asText().equals(purchase.id().toString())
            && order.path("amount").asInt(-1) == AMOUNT_PAISE
            && order.path("amount_paid").asInt(-1) == AMOUNT_PAISE
            && order.path("currency").asText().equals("INR")
            && order.path("status").asText().equals("paid")
            && payment.path("id").asText().equals(paymentId)
            && payment.path("order_id").asText().equals(orderId)
            && payment.path("amount").asInt(-1) == AMOUNT_PAISE
            && payment.path("currency").asText().equals("INR")
            && payment.path("status").asText().equals("captured")
            && payment.path("captured").asBoolean(false);
    }

    private Order toOrder(Purchase purchase) {
        return new Order(purchase.providerOrderId(), purchase.amountPaise(), purchase.currency());
    }

    private Purchase mapPurchase(ResultSet rs, int row) throws SQLException {
        var accessUntil = rs.getTimestamp("access_until");
        return new Purchase(
            rs.getObject("id", UUID.class),
            rs.getString("provider_order_id"),
            rs.getString("provider_payment_id"),
            rs.getInt("amount_paise"),
            rs.getString("currency"),
            rs.getString("status"),
            accessUntil == null ? null : accessUntil.toInstant()
        );
    }

    private void requireEnabled() {
        if (!config.enabled) throw error(HttpStatus.SERVICE_UNAVAILABLE, "One-time membership checkout is disabled");
    }

    private void requireTester(AppUser user) {
        if (!user.isPlatformAdmin()) throw error(HttpStatus.FORBIDDEN, "Administrator access required for membership testing");
        if (!user.isEmailVerified()) throw error(HttpStatus.FORBIDDEN, "Verify your email before purchasing");
    }

    private void requireTester(UUID actor) {
        requireTester(users.findById(actor)
            .orElseThrow(() -> error(HttpStatus.UNAUTHORIZED, "Sign in again")));
    }

    private static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }
}
