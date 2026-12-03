package com.stoxsim.finwiz.service;

import com.stoxsim.auth.repository.AppUserRepository;
import com.stoxsim.finwiz.api.FinwizResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FinwizAnswerReports {
    private static final Duration RETENTION = Duration.ofDays(90);
    private static final Base64.Encoder ENCODE = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODE = Base64.getUrlDecoder();

    public enum Reason { HARMFUL, MISLEADING, OTHER }

    public record Report(UUID id, String answer, Reason reason, Instant createdAt) { }

    private final JdbcTemplate db;
    private final AppUserRepository users;
    private final SecretKey key;
    private final Clock clock;

    public FinwizAnswerReports(JdbcTemplate db, AppUserRepository users, SecretKey key, Clock clock) {
        this.db = db;
        this.users = users;
        this.key = key;
        this.clock = clock;
    }

    public FinwizResponse attachReceipt(UUID user, FinwizResponse response) {
        if (!"analysis".equals(response.answerKind())) return response;
        String identity = UUID.randomUUID() + "." + clock.instant().plus(RETENTION).getEpochSecond();
        return response.withReportReceipt(identity + "." + ENCODE.encodeToString(signature(user, identity, response.answer())));
    }

    public void submit(UUID user, String receipt, String answer, Reason reason) {
        UUID id = verify(user, receipt, answer);
        db.update("""
            INSERT INTO finwiz_answer_report (id, user_id, answer, reason, created_at)
            VALUES (?, ?, ?, ?, ?) ON CONFLICT (id) DO NOTHING
            """, id, user, answer, reason.name(), Timestamp.from(clock.instant()));
    }

    public List<Report> pending(UUID actor) {
        requireAdmin(actor);
        return db.query("""
            SELECT id, answer, reason, created_at FROM finwiz_answer_report
            WHERE reviewed_at IS NULL AND created_at > ?
            ORDER BY created_at, id LIMIT 25
            """, (rs, row) -> new Report(rs.getObject("id", UUID.class), rs.getString("answer"),
                Reason.valueOf(rs.getString("reason")), rs.getTimestamp("created_at").toInstant()), cutoff());
    }

    public void review(UUID actor, UUID id) {
        requireAdmin(actor);
        int updated = db.update("""
            UPDATE finwiz_answer_report SET reviewed_at = COALESCE(reviewed_at, ?)
            WHERE id = ? AND created_at > ?
            """, Timestamp.from(clock.instant()), id, cutoff());
        if (updated == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Report no longer available");
    }

    @Scheduled(cron = "0 15 3 * * *", zone = "UTC")
    public void purgeExpired() {
        db.update("DELETE FROM finwiz_answer_report WHERE created_at <= ?", cutoff());
    }

    private Timestamp cutoff() {
        return Timestamp.from(clock.instant().minus(RETENTION));
    }

    private void requireAdmin(UUID actor) {
        if (users.findById(actor).filter(user -> user.isEmailVerified() && user.isPlatformAdmin()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Verified administrator required");
        }
    }

    private UUID verify(UUID user, String receipt, String answer) {
        String[] parts = receipt.split("\\.", -1);
        if (parts.length != 3 || answer.indexOf(0) >= 0) throw invalidReceipt();
        try {
            UUID id = UUID.fromString(parts[0]);
            long expiresAt = Long.parseLong(parts[1]);
            byte[] supplied = DECODE.decode(parts[2]);
            byte[] expected = signature(user, parts[0] + "." + parts[1], answer);
            if (expiresAt <= clock.instant().getEpochSecond() || !MessageDigest.isEqual(expected, supplied)) {
                throw invalidReceipt();
            }
            return id;
        } catch (IllegalArgumentException e) {
            throw invalidReceipt();
        }
    }

    // Reports prove the answer belongs to this learner without retaining unreported chat text.
    private byte[] signature(UUID user, String identity, String answer) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return mac.doFinal(("stoxsim-finwiz-report-v1\n" + user + "\n" + identity + "\n" + answer)
                .getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot sign Finwiz answer receipts", e);
        }
    }

    private static ResponseStatusException invalidReceipt() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "This answer can no longer be reported");
    }
}
