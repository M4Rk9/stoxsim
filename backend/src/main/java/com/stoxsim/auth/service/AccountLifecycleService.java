package com.stoxsim.auth.service;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import com.stoxsim.auth.api.dto.AccountEventResponse;
import com.stoxsim.auth.api.dto.SessionResponse;
import com.stoxsim.auth.config.AuthProperties;
import com.stoxsim.auth.domain.AppUser;
import com.stoxsim.auth.repository.AppUserRepository;
import com.stoxsim.auth.repository.RefreshTokenRepository;
import com.stoxsim.common.error.UnauthorizedException;
import com.stoxsim.billing.BillingAccountGuard;

@Service
public class AccountLifecycleService {

    public void recordSignup(UUID userId, String method, String source, String userAgent) {
        jdbcTemplate.update("INSERT INTO signup_attribution(user_id,source,device,method) VALUES (?,?,?,?) ON CONFLICT (user_id) DO NOTHING",
            userId, com.stoxsim.analytics.service.SignupAttribution.source(source),
            com.stoxsim.analytics.service.SignupAttribution.device(userAgent), method);
    }

    private static final Duration PASSWORD_RESET_COOLDOWN = Duration.ofMinutes(1);
    private static final Duration PASSWORD_RESET_WINDOW = Duration.ofHours(1);
    private static final int PASSWORD_RESET_WINDOW_LIMIT = 5;

    private final AppUserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final AccountTokenService accountTokenService;
    private final AccountMailService mailService;
    private final AuthProperties properties;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final BillingAccountGuard billing;
    private final com.stoxsim.rewards.ReferralService referrals;

    public AccountLifecycleService(
        AppUserRepository userRepository,
        RefreshTokenRepository refreshTokenRepository,
        PasswordEncoder passwordEncoder,
        TokenService tokenService,
        AccountTokenService accountTokenService,
        AccountMailService mailService,
        AuthProperties properties,
        JdbcTemplate jdbcTemplate,
        TransactionTemplate transactionTemplate,
        BillingAccountGuard billing,
        com.stoxsim.rewards.ReferralService referrals
    ) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.accountTokenService = accountTokenService;
        this.mailService = mailService;
        this.properties = properties;
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.billing = billing;
        this.referrals = referrals;
    }

    public void attributeReferral(AppUser user, String googleSubject, String referralCode) {
        if (referralCode != null) referrals.attribute(user.getId(), user.getEmail(), googleSubject, referralCode);
    }

    @Transactional
    public void sendVerification(UUID userId) {
        AppUser user = requireUserForUpdate(userId);
        if (user.isEmailVerified()) {
            return;
        }
        String token = accountTokenService.issue(
            userId,
            AccountTokenService.EMAIL_VERIFICATION,
            Duration.ofMinutes(properties.getEmailVerificationMinutes())
        );
        mailService.sendVerification(user, token);
        audit(userId, "EMAIL_VERIFICATION_REQUESTED", null);
    }

    public boolean resendVerification(UUID userId) {
        VerificationDelivery delivery = transactionTemplate.execute(status -> {
            AppUser user = requireUserForUpdate(userId);
            if (user.isEmailVerified()) {
                return null;
            }
            String token = accountTokenService.issue(
                userId,
                AccountTokenService.EMAIL_VERIFICATION,
                Duration.ofMinutes(properties.getEmailVerificationMinutes())
            );
            return new VerificationDelivery(user, token);
        });
        if (delivery == null) {
            return true;
        }
        boolean delivered = mailService.resendVerification(delivery.user(), delivery.token());
        transactionTemplate.executeWithoutResult(status -> audit(
            userId,
            delivered ? "EMAIL_VERIFICATION_SENT" : "EMAIL_VERIFICATION_DELIVERY_FAILED",
            null
        ));
        return delivered;
    }

    private record VerificationDelivery(AppUser user, String token) {
    }

    @Transactional
    public void verifyEmail(String rawToken) {
        UUID userId = accountTokenService.consume(
            rawToken,
            AccountTokenService.EMAIL_VERIFICATION
        );
        AppUser user = requireUserForUpdate(userId);
        user.markEmailVerified();
        audit(userId, "EMAIL_VERIFIED", null);
    }

    @Transactional
    public void requestPasswordReset(String email) {
        jdbcTemplate.query("SELECT id FROM app_user WHERE lower(email) = ?",
            (rs, row) -> rs.getObject("id", UUID.class), normalizeEmail(email)).stream().findFirst().ifPresent(userId -> {
            AppUser locked = requireUserForUpdate(userId);
            if (!locked.getEmail().equalsIgnoreCase(normalizeEmail(email))) return;
            // Count all issuances, including consumed links. Holding the user lock
            // makes the budget shared and atomic across requests and app instances.
            Instant now = Instant.now();
            List<Instant> recent = jdbcTemplate.query("""
                SELECT created_at FROM account_token
                WHERE user_id = ? AND purpose = ? AND created_at > ?
                ORDER BY created_at DESC LIMIT ?
                """, (rs, row) -> rs.getTimestamp("created_at").toInstant(),
                userId, AccountTokenService.PASSWORD_RESET,
                Timestamp.from(now.minus(PASSWORD_RESET_WINDOW)), PASSWORD_RESET_WINDOW_LIMIT);
            if (recent.size() >= PASSWORD_RESET_WINDOW_LIMIT
                || (!recent.isEmpty() && recent.getFirst().isAfter(now.minus(PASSWORD_RESET_COOLDOWN)))) {
                // Keep the generic accepted response and preserve the existing link.
                return;
            }
            String token = accountTokenService.issue(
                locked.getId(),
                AccountTokenService.PASSWORD_RESET,
                Duration.ofMinutes(properties.getPasswordResetMinutes())
            );
            mailService.sendPasswordReset(locked, token);
            audit(locked.getId(), "PASSWORD_RESET_REQUESTED", null);
        });
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        UUID userId = accountTokenService.consume(
            rawToken,
            AccountTokenService.PASSWORD_RESET
        );
        AppUser user = requireUserForUpdate(userId);
        user.changePassword(passwordEncoder.encode(newPassword));
        invalidateAccountLinks(userId);
        revokeAllSessions(userId);
        audit(userId, "PASSWORD_RESET", null);
    }

    @Transactional(readOnly = true)
    public List<SessionResponse> sessions(UUID userId, String currentRawToken) {
        String currentHash = StringUtils.hasText(currentRawToken)
            ? tokenService.hash(currentRawToken)
            : null;
        return refreshTokenRepository.findActiveByUserId(userId, Instant.now())
            .stream()
            .map(token -> SessionResponse.from(
                token,
                currentHash != null && currentHash.equals(token.getTokenHash())
            ))
            .toList();
    }

    @Transactional
    public void revokeSession(UUID userId, UUID sessionId) {
        userRepository.findByIdForUpdate(userId).orElseThrow(() -> new UnauthorizedException("User no longer exists"));
        if (refreshTokenRepository.revokeActiveSession(userId, sessionId, Instant.now()) == 0) {
            throw new UnauthorizedException("Session is no longer active");
        }
        audit(userId, "SESSION_REVOKED", null);
    }

    @Transactional
    public void logoutAll(UUID userId) {
        revokeAllSessions(userId);
        audit(userId, "ALL_SESSIONS_REVOKED", null);
    }

    @Transactional
    public void revokeAllSessions(UUID userId) {
        userRepository.findByIdForUpdate(userId).orElseThrow(() -> new UnauthorizedException("User no longer exists"));
        refreshTokenRepository.revokeAllActive(userId, Instant.now());
        jdbcTemplate.update("DELETE FROM notification_device WHERE user_id=?", userId);
    }

    @Transactional
    public Map<String, Object> exportAccount(UUID userId) {
        requireUser(userId);
        Map<String, Object> export = new LinkedHashMap<>();
        export.put("exportedAt", Instant.now());
        export.put("derivativesWallet", jdbcTemplate.queryForList(
            "SELECT cash, realized_pnl FROM derivative_wallet WHERE user_id=?", userId));
        export.put("derivativesPositions", jdbcTemplate.queryForList("""
            SELECT c.symbol,c.provider_key,c.expiry,c.kind,c.lot_size,p.direction,p.lots,p.average_entry,p.reserved_margin
            FROM derivative_position p JOIN derivative_contract c ON c.id=p.contract_id
            WHERE p.user_id=? ORDER BY c.expiry,c.symbol
            """, userId));
        export.put("derivativesBaskets", jdbcTemplate.queryForList(
            "SELECT id,request_key,filled_at FROM derivative_basket WHERE user_id=? ORDER BY filled_at,id", userId));
        export.put("derivativesPendingOrders", jdbcTemplate.queryForList("""
            SELECT o.id,c.symbol,c.provider_key,c.expiry,c.kind AS contract_kind,c.lot_size,
                   o.action,o.lots,o.kind AS order_kind,o.threshold,o.status,o.created_at,o.updated_at
            FROM derivative_pending_order o JOIN derivative_contract c ON c.id=o.contract_id
            WHERE o.user_id=? ORDER BY o.created_at,o.id
            """, userId));
        export.put("finwizAnswerReports", jdbcTemplate.queryForList("""
            SELECT id,answer,reason,created_at,reviewed_at FROM finwiz_answer_report
            WHERE user_id=? AND created_at>now()-interval '90 days' ORDER BY created_at,id
            """, userId));
        export.put("derivativesFills", jdbcTemplate.queryForList("""
            SELECT c.symbol,c.provider_key,c.expiry,c.kind,c.lot_size,f.action,f.lots,f.price,f.cash_change,f.realized_pnl,f.filled_at,f.basket_id
            FROM derivative_fill f JOIN derivative_contract c ON c.id=f.contract_id
            WHERE f.user_id=? ORDER BY f.filled_at,f.id
            """, userId));
        export.put("learnerProfile", jdbcTemplate.queryForList(
            "SELECT experience_level,learning_objective,preferred_market,updated_at FROM learner_profile WHERE user_id=?", userId));
        export.put("signupAttribution", jdbcTemplate.queryForList("SELECT source,device,method,recorded_at FROM signup_attribution WHERE user_id=?", userId));
        export.put("referralCode", jdbcTemplate.queryForList("SELECT code FROM referral_code WHERE referrer_id=?", userId));
        export.put("referrals", jdbcTemplate.queryForList("""
            SELECT id,status,rejection,created_at,qualified_at,reviewed_at,
                CASE WHEN referrer_id=? THEN 'INVITER' ELSE 'LEARNER' END AS role
            FROM referral_attribution WHERE referrer_id=? OR referred_id=? ORDER BY created_at,id
            """, userId,userId,userId));
        export.put("virtualRewards", jdbcTemplate.queryForList("""
            SELECT t.id,t.source,t.reverses_id,t.created_at,e.account_id,e.currency,e.amount
            FROM virtual_reward_transaction t JOIN virtual_reward_entry e ON e.transaction_id=t.id
            JOIN virtual_account a ON a.id=e.account_id WHERE a.user_id=? ORDER BY t.created_at,t.id,e.currency
            """, userId));
        export.put("decisionReflections", jdbcTemplate.queryForList(
            "SELECT id,account_id,order_id,reason,assumptions,risks,expected_outcome,reflection,created_at,updated_at,strategy_exchange,strategy_symbol,horizon,target,invalidation,review_on,reviewed_at,strategy_created_at FROM decision_reflection WHERE user_id=? ORDER BY created_at,id", userId));
        export.put("finwizUsage", jdbcTemplate.queryForList(
            "SELECT usage_day,provider_attempts FROM finwiz_usage_daily WHERE user_id=? ORDER BY usage_day", userId));
        export.put("billingPurchases", billing.export(userId));
        export.put("notificationPreferences", jdbcTemplate.queryForList("SELECT learning,competitions,portfolio_education,product_announcements,promotional_messages,push_enabled,email_digest,updated_at FROM notification_settings WHERE user_id=?", userId));
        export.put("notifications", jdbcTemplate.queryForList("SELECT id,category,title,body,href,created_at,read_at,promotional FROM user_notification WHERE user_id=? ORDER BY created_at,id", userId));
        export.put("notificationDevices", jdbcTemplate.queryForList("SELECT platform,updated_at FROM notification_device WHERE user_id=?", userId));
        export.put("notificationSuppression", jdbcTemplate.queryForList("SELECT reason,created_at FROM notification_suppression WHERE user_id=?", userId));
        export.put("guidedJourneyEvents", jdbcTemplate.queryForList("SELECT step,completed_at FROM guided_journey_event WHERE user_id=? ORDER BY completed_at,step", userId));
        export.put("scenarioRuns", jdbcTemplate.queryForList("SELECT request_id,account_id,request_payload,result_payload,created_at FROM scenario_run WHERE user_id=? ORDER BY created_at",userId));
        export.put("scenarioCredits", jdbcTemplate.queryForList("SELECT scenario_free_used,scenario_paid_used,scenario_credit_period_end FROM user_subscription WHERE user_id=?",userId));
        export.put("portfolioHistory", jdbcTemplate.queryForList("SELECT h.account_id,h.observed_day,h.observed_at,h.currency,h.equity,h.quality FROM portfolio_history h JOIN virtual_account a ON a.id=h.account_id WHERE a.user_id=? ORDER BY h.account_id,h.observed_day",userId));
        export.put("profile", jdbcTemplate.queryForMap(
            """
            SELECT id, email, display_name, platform_role, email_verified_at,
                   terms_accepted_at, terms_version, privacy_version, is_test_account,
                   created_at, updated_at
            FROM app_user
            WHERE id = ?
            """,
            userId
        ));
        export.put("accounts", jdbcTemplate.queryForList(
            "SELECT * FROM virtual_account WHERE user_id = ? ORDER BY account_kind, market_region, sandbox_slot",
            userId
        ));
        export.put("subscription", jdbcTemplate.queryForList(
            """
            SELECT plan, subscription_status, billing_provider,
                   provider_customer_reference, provider_subscription_reference,
                   current_period_end, created_at, updated_at
            FROM user_subscription
            WHERE user_id = ?
            """,
            userId
        ));
        export.put("holdings", jdbcTemplate.queryForList(
            """
            SELECT holding.*
            FROM holding
            JOIN virtual_account account ON account.id = holding.account_id
            WHERE account.user_id = ?
            ORDER BY holding.created_at
            """,
            userId
        ));
        export.put("orders", jdbcTemplate.queryForList(
            """
            SELECT paper_order.*
            FROM paper_order
            JOIN virtual_account account ON account.id = paper_order.account_id
            WHERE account.user_id = ?
            ORDER BY paper_order.created_at
            """,
            userId
        ));
        export.put("trades", jdbcTemplate.queryForList(
            """
            SELECT trade.*
            FROM trade
            JOIN virtual_account account ON account.id = trade.account_id
            WHERE account.user_id = ?
            ORDER BY trade.executed_at
            """,
            userId
        ));
        export.put("ledger", jdbcTemplate.queryForList(
            """
            SELECT account_ledger.*
            FROM account_ledger
            JOIN virtual_account account ON account.id = account_ledger.account_id
            WHERE account.user_id = ?
            ORDER BY account_ledger.created_at
            """,
            userId
        ));
        export.put("watchlists", jdbcTemplate.queryForList(
            "SELECT * FROM watchlist WHERE user_id = ? ORDER BY created_at",
            userId
        ));
        export.put("watchlistItems", jdbcTemplate.queryForList(
            """
            SELECT item.*
            FROM watchlist_item item
            JOIN watchlist list ON list.id = item.watchlist_id
            WHERE list.user_id = ?
            ORDER BY item.created_at
            """,
            userId
        ));
        export.put("weeklyReportPreference", jdbcTemplate.queryForList(
            "SELECT * FROM weekly_report_preference WHERE user_id = ?",
            userId
        ));
        export.put("weeklyPortfolioReports", jdbcTemplate.queryForList(
            """
            SELECT * FROM weekly_portfolio_report
            WHERE user_id = ?
            ORDER BY period_end
            """,
            userId
        ));
        export.put("learningProgression", jdbcTemplate.queryForList(
            "SELECT * FROM learner_progression WHERE user_id = ?",
            userId
        ));
        export.put("missionCompletions", jdbcTemplate.queryForList(
            """
            SELECT * FROM mission_completion
            WHERE user_id = ?
            ORDER BY completed_at
            """,
            userId
        ));
        export.put("achievementUnlocks", jdbcTemplate.queryForList(
            """
            SELECT * FROM achievement_unlock
            WHERE user_id = ?
            ORDER BY unlocked_at
            """,
            userId
        ));
        export.put("competitionEntries", jdbcTemplate.queryForList(
            """
            SELECT entry.id, entry.season_id, season.code AS season_code,
                   entry.baseline_value, entry.latest_value,
                   entry.return_percent, entry.data_status,
                   entry.joined_at, entry.valued_at
            FROM competition_entry entry
            JOIN competition_season season ON season.id = entry.season_id
            WHERE entry.user_id = ?
            ORDER BY entry.joined_at
            """,
            userId
        ));
        export.put("ownedPrivateLeagues", jdbcTemplate.queryForList(
            """
            SELECT league.id, league.season_id, league.name,
                   league.max_members, league.created_at, league.updated_at
            FROM private_league league
            WHERE league.owner_user_id = ?
            ORDER BY league.created_at
            """,
            userId
        ));
        export.put("privateLeagueMemberships", jdbcTemplate.queryForList(
            """
            SELECT member.id, member.league_id, league.name,
                   member.member_role, member.joined_at
            FROM league_member member
            JOIN private_league league ON league.id = member.league_id
            WHERE member.user_id = ?
            ORDER BY member.joined_at
            """,
            userId
        ));
        export.put("campusVerificationRequests", jdbcTemplate.queryForList(
            """
            SELECT id, institution_name, email_domain, website_url,
                   request_status, review_note, submitted_at, reviewed_at
            FROM campus_verification_request
            WHERE requester_user_id = ?
            ORDER BY submitted_at
            """,
            userId
        ));
        export.put("campusMembership", jdbcTemplate.queryForList(
            """
            SELECT membership.id, institution.id AS institution_id,
                   institution.name AS institution_name,
                   institution.email_domain, institution.website_url,
                   institution.verified_at, membership.member_role,
                   membership.joined_at
            FROM campus_membership membership
            JOIN campus_institution institution
              ON institution.id = membership.institution_id
            WHERE membership.user_id = ?
            """,
            userId
        ));
        export.put("testBilling", jdbcTemplate.queryForList("SELECT id,plan,provider_id,status,current_period_end,paid_count,benefits_enabled,benefit_status,access_until,paid_through,cancellation_status,cancel_at,cancellation_requested_at,created_at FROM razorpay_test_subscription WHERE user_id=? ORDER BY created_at", userId));
        export.put("campusJoinRequests", jdbcTemplate.queryForList("SELECT * FROM campus_join_request WHERE user_id=? ORDER BY submitted_at", userId));
        export.put("campusCompetitionEntries", jdbcTemplate.queryForList("SELECT * FROM campus_competition_entry WHERE user_id=? ORDER BY joined_at", userId));
        export.put("campusModerationActions", jdbcTemplate.queryForList("SELECT institution_id,competition_id,action,created_at FROM campus_audit WHERE actor_user_id=? OR target_user_id=? ORDER BY created_at", userId,userId));
        export.put("productActivity", jdbcTemplate.queryForList("""
            SELECT event_day, event_name, schema_version, first_at FROM product_activity
            WHERE user_id = ? AND event_day >= (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')::date - 179
            ORDER BY event_day, event_name
            """, userId));
        export.put("googleIdentities", jdbcTemplate.queryForList(
            "SELECT subject, created_at FROM google_identity WHERE user_id = ?", userId));
        export.put("securityEvents", events(userId));
        audit(userId, "ACCOUNT_DATA_EXPORTED", null);
        return export;
    }

    @Transactional
    public void deleteAccount(UUID userId, String password) {
        AppUser user = requireUserForUpdate(userId);
        if (!user.hasPassword() || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new UnauthorizedException("Password is incorrect");
        }
        deleteVerifiedAccount(userId);
    }

    /** Call only after fresh credential verification, within the caller's transaction. */
    @Transactional
    public void deleteVerifiedAccount(UUID userId) {
        AppUser user = requireUserForUpdate(userId);
        billing.requireDeletionAllowed(userId);
        referrals.rememberDeletedIdentity(userId, user.getEmail());
        audit(userId, "ACCOUNT_DELETED", "User requested permanent deletion");
        jdbcTemplate.update(
            "UPDATE account_event SET detail = NULL WHERE user_id = ?",
            userId
        );
        userRepository.delete(user);
        userRepository.flush();
    }

    @Transactional(readOnly = true)
    public List<AccountEventResponse> events(UUID userId) {
        return jdbcTemplate.query(
            """
            SELECT id, event_type, detail, created_at
            FROM account_event
            WHERE user_id = ?
            ORDER BY created_at DESC
            LIMIT 50
            """,
            (resultSet, rowNumber) -> new AccountEventResponse(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("event_type"),
                resultSet.getString("detail"),
                resultSet.getTimestamp("created_at").toInstant()
            ),
            userId
        );
    }

    public void audit(UUID userId, String type, String detail) {
        // Tokens are not tied to refresh-session IDs. Conservatively unregister
        // this account's devices on logout or a single-session revocation.
        if ("SIGNED_OUT".equals(type) || "SESSION_REVOKED".equals(type)) {
            jdbcTemplate.update("DELETE FROM notification_device WHERE user_id=?", userId);
        }
        String safeDetail = StringUtils.hasText(detail)
            ? detail.substring(0, Math.min(detail.length(), 200))
            : null;
        jdbcTemplate.update(
            """
            INSERT INTO account_event (id, user_id, event_type, detail, created_at)
            VALUES (?, ?, ?, ?, ?)
            """,
            UUID.randomUUID(),
            userId,
            type,
            safeDetail,
            Timestamp.from(Instant.now())
        );
    }

    private AppUser requireUser(UUID userId) {
        return userRepository.findById(userId)
            .orElseThrow(() -> new UnauthorizedException("User no longer exists"));
    }

    @Transactional
    public void invalidateAccountLinks(UUID userId) {
        accountTokenService.invalidateAll(userId);
    }

    private AppUser requireUserForUpdate(UUID userId) {
        return userRepository.findByIdForUpdate(userId)
            .orElseThrow(() -> new UnauthorizedException("User no longer exists"));
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
