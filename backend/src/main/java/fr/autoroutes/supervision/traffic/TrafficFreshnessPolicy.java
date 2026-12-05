package fr.autoroutes.supervision.traffic;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Seuils de fraîcheur rapportés à la période de publication de la source (ADR 0001, section 7) :
 * temps réel ≤ période + marge, récent ≤ 2 × période, dégradé ≤ 5 × période, périmé au-delà.
 */
final class TrafficFreshnessPolicy {

    private final Duration defaultPeriod;
    private final Duration realtimeMargin;

    TrafficFreshnessPolicy(Duration defaultPeriod, Duration realtimeMargin) {
        this.defaultPeriod = Objects.requireNonNull(defaultPeriod);
        this.realtimeMargin = Objects.requireNonNull(realtimeMargin);
    }

    TrafficFreshness evaluate(Instant observedAt, int periodSeconds, Instant now) {
        if (observedAt == null || now == null) {
            return TrafficFreshness.STALE;
        }
        var age = Duration.between(observedAt, now);
        if (age.isNegative()) {
            return TrafficFreshness.REALTIME;
        }
        var period = periodSeconds > 0 ? Duration.ofSeconds(periodSeconds) : defaultPeriod;
        if (age.compareTo(period.plus(realtimeMargin)) <= 0) {
            return TrafficFreshness.REALTIME;
        }
        if (age.compareTo(period.multipliedBy(2)) <= 0) {
            return TrafficFreshness.RECENT;
        }
        if (age.compareTo(period.multipliedBy(5)) <= 0) {
            return TrafficFreshness.DEGRADED;
        }
        return TrafficFreshness.STALE;
    }
}
