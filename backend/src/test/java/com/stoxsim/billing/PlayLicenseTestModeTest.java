package com.stoxsim.billing;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.stoxsim.auth.domain.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

class PlayLicenseTestModeTest {
    private static final String SITE = "https://billing-test.example";
    private final JdbcTemplate db = mock(JdbcTemplate.class);

    @Test void profileIsExplicitAndChecksTheConnectedDatabase() {
        var production = new PlayLicenseTestMode(new MockEnvironment(), db, "https://stoxsim.com", "");
        assertThat(production.enabled()).isFalse();
        verifyNoInteractions(db);

        var staging = environment();
        when(db.queryForObject("SELECT current_database()", String.class)).thenReturn("stoxsim");
        assertThatThrownBy(() -> new PlayLicenseTestMode(staging, db, SITE, "tester@example.test"))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("dedicated database");
    }

    @Test void acceptsASeparateSiteAndAllowlistedEmail() {
        var staging = environment();
        when(db.queryForObject("SELECT current_database()", String.class)).thenReturn(PlayLicenseTestMode.DATABASE);
        var mode = new PlayLicenseTestMode(staging, db, SITE, " Tester@Example.Test ");
        assertThat(mode.enabled()).isTrue();
        assertThat(mode.allows(new AppUser("tester@example.test", "", "Tester"))).isTrue();
        assertThat(mode.allows(new AppUser("other@example.test", "", "Other"))).isFalse();
        assertThatThrownBy(() -> new PlayLicenseTestMode(staging, db, "https://API.STOXSIM.COM./", "tester@example.test"))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new PlayLicenseTestMode(staging, db, SITE, ""))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test void testModeRejectsLiveActivationAndProductionNotifications() {
        var mode = mock(PlayLicenseTestMode.class);
        when(mode.enabled()).thenReturn(true);
        assertThat(config(false, SITE, mode).playEnabled).isTrue();
        assertThatThrownBy(() -> config(true, SITE, mode)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> config(false, "https://api.stoxsim.com", mode)).isInstanceOf(IllegalStateException.class);
    }

    private BillingConfig config(boolean liveApproved, String origin, PlayLicenseTestMode mode) {
        return new BillingConfig(liveApproved, false, "", "", "", "", "", false,
            "com.stoxsim.app", "plus", "pro", "monthly", "monthly", "/test-credentials.json",
            "a".repeat(64), origin + "/api/v1/billing/play/notifications", "push@fixture.iam.gserviceaccount.com", false, false, "", mode);
    }

    private MockEnvironment environment() {
        var environment = new MockEnvironment();
        environment.setActiveProfiles(PlayLicenseTestMode.PROFILE);
        return environment;
    }
}
