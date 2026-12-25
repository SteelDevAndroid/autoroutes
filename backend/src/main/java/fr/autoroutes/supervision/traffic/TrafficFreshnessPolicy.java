package fr.autoroutes.supervision.traffic;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Seuils de fraîcheur rapportés à la période de publication de la source (ADR 0001, section 7) :
 * temps réel ≤ 2 × période + marge, récent ≤ 3 × période + marge, dégradé ≤ 5 × période, périmé au-delà.
 *
 * <p>Deux périodes et non une : QTV-DIR publie une mesure près d'une période après son heure d'observation, et elle
 * reste la plus récente disponible pendant une période de plus. Un seuil plus court déclasse une source saine.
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
        if (age.compareTo(period.multipliedBy(2).plus(realtimeMargin)) <= 0) {
            return TrafficFreshness.REALTIME;
        }
        if (age.compareTo(period.multipliedBy(3).plus(realtimeMargin)) <= 0) {
            return TrafficFreshness.RECENT;
        }
        if (age.compareTo(period.multipliedBy(5)) <= 0) {
            return TrafficFreshness.DEGRADED;
        }
        return TrafficFreshness.STALE;
    }
}
