package com.stoxsim.billing;

import java.util.UUID;
import com.stoxsim.auth.repository.AppUserRepository;
import com.stoxsim.subscription.provider.RazorpayTestConfig;
import com.stoxsim.subscription.service.TestBenefitService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** End sandbox-only access before the live backend reports readiness. */
@Component
public class RazorpayLiveActivation implements ApplicationRunner {
    private final BillingConfig live;
    private final JdbcTemplate db;
    private final AppUserRepository users;
    private final TestBenefitService benefits;

    public RazorpayLiveActivation(BillingConfig live, RazorpayTestConfig test,
            RazorpayMembershipConfig membership, JdbcTemplate db, AppUserRepository users, TestBenefitService benefits) {
        if (live.razorpayEnabled && (test.enabled || membership.enabled))
            throw new IllegalStateException("Disable both Razorpay test checkouts before enabling live web billing");
        if (live.razorpayEnabled && (live.webhookSecret.equals(live.keySecret) || live.webhookSecret.equals(test.webhookSecret)))
            throw new IllegalStateException("Configure a dedicated live Razorpay webhook secret");
        this.live = live;
        this.db = db;
        this.users = users;
        this.benefits = benefits;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!live.razorpayEnabled) return;
        record TestGrant(UUID id, UUID user) {}
        var grants = db.query("""
            SELECT id,user_id FROM razorpay_test_subscription WHERE benefits_enabled ORDER BY user_id,id
            """, (rs, n) -> new TestGrant(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)));
        for (var grant : grants) {
            users.findByIdForUpdate(grant.user()).orElseThrow();
            db.update("UPDATE razorpay_test_subscription SET benefits_enabled=false,benefit_status='OFF',access_until=NULL WHERE id=?", grant.id());
            benefits.sync(grant.id());
        }
        // This column was populated exclusively by the test-only one-time membership adapter.
        db.update("UPDATE user_subscription SET membership_access_until=NULL WHERE membership_access_until IS NOT NULL");
    }
}
