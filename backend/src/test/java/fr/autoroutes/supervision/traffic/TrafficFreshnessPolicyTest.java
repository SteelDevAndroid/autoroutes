package fr.autoroutes.supervision.traffic;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class TrafficFreshnessPolicyTest {

    private final TrafficFreshnessPolicy policy =
            new TrafficFreshnessPolicy(Duration.ofMinutes(6), Duration.ofMinutes(2));

    @Test
    void classifiesThresholdsFromObservedAtRelativeToSourcePeriod() {
        var now = Instant.parse("2026-12-05T12:00:00Z");

        assertThat(policy.evaluate(now.minusSeconds(360 + 120), 360, now)).isEqualTo(TrafficFreshness.REALTIME);
        assertThat(policy.evaluate(now.minusSeconds(360 + 121), 360, now)).isEqualTo(TrafficFreshness.RECENT);
        assertThat(policy.evaluate(now.minusSeconds(720), 360, now)).isEqualTo(TrafficFreshness.RECENT);
        assertThat(policy.evaluate(now.minusSeconds(721), 360, now)).isEqualTo(TrafficFreshness.DEGRADED);
        assertThat(policy.evaluate(now.minusSeconds(1800), 360, now)).isEqualTo(TrafficFreshness.DEGRADED);
        assertThat(policy.evaluate(now.minusSeconds(1801), 360, now)).isEqualTo(TrafficFreshness.STALE);
        assertThat(policy.evaluate(null, 360, now)).isEqualTo(TrafficFreshness.STALE);
    }

    @Test
    void fallsBackToDefaultPeriodWhenSourcePeriodMissingOrZero() {
        var now = Instant.parse("2026-12-05T12:00:00Z");
        assertThat(policy.evaluate(now.minus(Duration.ofMinutes(10)), 0, now)).isEqualTo(TrafficFreshness.RECENT);
        assertThat(policy.evaluate(now.minus(Duration.ofMinutes(35)), 0, now)).isEqualTo(TrafficFreshness.STALE);
    }
}
