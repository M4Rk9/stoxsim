package com.stoxsim.billing;

import java.net.URI;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import com.stoxsim.auth.domain.AppUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
final class PlayLicenseTestMode {
    static final String PROFILE = "play-license-test";
    static final String DATABASE = "stoxsim_play_license_test";
    private static final Set<String> PRODUCTION_HOSTS = Set.of(
        "stoxsim.com", "www.stoxsim.com", "api.stoxsim.com");

    private final boolean enabled;
    private final Set<String> testers;

    PlayLicenseTestMode(Environment environment, JdbcTemplate db,
        @Value("${stoxsim.frontend-url}") String frontendUrl,
        @Value("${STOXSIM_PLAY_LICENSE_TEST_EMAILS:}") String emails) {
        enabled = environment.matchesProfiles(PROFILE);
        testers = Arrays.stream(emails.split(",")).map(PlayLicenseTestMode::normalize)
            .filter(email -> !email.isEmpty()).collect(Collectors.toUnmodifiableSet());
        if (enabled && (!isolatedHttpsUrl(frontendUrl) || testers.isEmpty()
            || testers.stream().anyMatch(email -> !email.matches("[^@\\s]+@[^@\\s]+"))
            || !DATABASE.equals(db.queryForObject("SELECT current_database()", String.class)))) {
            throw new IllegalStateException("Play license testing requires its dedicated database, a separate HTTPS site and tester emails");
        }
    }

    boolean enabled() { return enabled; }

    boolean allows(AppUser user) {
        return !enabled || testers.contains(normalize(user.getEmail()));
    }

    static boolean isolatedHttpsUrl(String value) {
        try {
            URI url = URI.create(value);
            String host = url.getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT).replaceFirst("\\.$", "");
            return "https".equalsIgnoreCase(url.getScheme()) && !PRODUCTION_HOSTS.contains(host)
                && url.getUserInfo() == null && url.getQuery() == null && url.getFragment() == null;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
