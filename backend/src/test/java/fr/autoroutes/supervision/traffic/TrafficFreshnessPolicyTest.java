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

        assertThat(policy.evaluate(now.minusSeconds(720 + 120), 360, now)).isEqualTo(TrafficFreshness.REALTIME);
        assertThat(policy.evaluate(now.minusSeconds(720 + 121), 360, now)).isEqualTo(TrafficFreshness.RECENT);
        assertThat(policy.evaluate(now.minusSeconds(1200), 360, now)).isEqualTo(TrafficFreshness.RECENT);
        assertThat(policy.evaluate(now.minusSeconds(1201), 360, now)).isEqualTo(TrafficFreshness.DEGRADED);
        assertThat(policy.evaluate(now.minusSeconds(1800), 360, now)).isEqualTo(TrafficFreshness.DEGRADED);
        assertThat(policy.evaluate(now.minusSeconds(1801), 360, now)).isEqualTo(TrafficFreshness.STALE);
        assertThat(policy.evaluate(null, 360, now)).isEqualTo(TrafficFreshness.STALE);
    }

    @Test
    void healthyQtvSourceStaysRealtimeUntilNextPublicationIsCollected() {
        // Relevé du 25 décembre 2026 : publication 5 min 50 s après la mesure, puis lecture au plus 70 s plus tard.
        var observedAt = Instant.parse("2026-12-25T16:30:00Z");
        var justBeforeNext = observedAt.plus(Duration.ofMinutes(6)).plusSeconds(350 + 70);
        assertThat(policy.evaluate(observedAt, 360, justBeforeNext)).isEqualTo(TrafficFreshness.REALTIME);
    }

    @Test
    void fallsBackToDefaultPeriodWhenSourcePeriodMissingOrZero() {
        var now = Instant.parse("2026-12-05T12:00:00Z");
        assertThat(policy.evaluate(now.minus(Duration.ofMinutes(18)), 0, now)).isEqualTo(TrafficFreshness.RECENT);
        assertThat(policy.evaluate(now.minus(Duration.ofMinutes(35)), 0, now)).isEqualTo(TrafficFreshness.STALE);
    }
}
