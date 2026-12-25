package fr.autoroutes.supervision.traffic;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class SourceViewTest {

    private static final Duration GRACE = Duration.ofMinutes(5);
    private static final Instant NEXT = Instant.parse("2026-12-25T16:31:00Z");

    @Test
    void sourceIsStaleOnceCollectorMissesItsNextAttempt() {
        assertThat(source("ACTIVE", NEXT).staleIfSilent(NEXT.plus(GRACE), GRACE).status()).isEqualTo("ACTIVE");
        assertThat(source("ACTIVE", NEXT).staleIfSilent(NEXT.plus(GRACE).plusSeconds(1), GRACE).status()).isEqualTo("STALE");
        assertThat(source("ERROR", NEXT).staleIfSilent(NEXT.plus(Duration.ofHours(1)), GRACE).status()).isEqualTo("STALE");
    }

    @Test
    void suspensionAndDisabledSourcesAreNotSilence() {
        // Suspendue : le prochain essai est annoncé 15 min plus tard, le silence d'ici là est attendu.
        assertThat(source("SUSPENDED", NEXT.plus(Duration.ofMinutes(15))).staleIfSilent(NEXT.plus(Duration.ofMinutes(14)), GRACE)
                .status()).isEqualTo("SUSPENDED");
        assertThat(source("DISABLED", null).staleIfSilent(NEXT.plus(Duration.ofDays(3)), GRACE).status()).isEqualTo("DISABLED");
    }

    private static TrafficViews.SourceView source(String status, Instant nextAttemptAt) {
        return new TrafficViews.SourceView("dir-qtv", "Bison Futé – DIR", null, null, null, null, "NON_CONCEDED", 360, null,
                status, null, null, null, null, null, null, 0, nextAttemptAt, 0, null);
    }
}
