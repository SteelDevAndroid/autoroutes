package fr.autoroutes.collector.dir;

import fr.autoroutes.collector.datex.QtvDocument;
import fr.autoroutes.collector.model.Rejection;
import fr.autoroutes.collector.model.TrafficMeasurement;
import java.time.Instant;

/**
 * Règles de normalisation des mesures, testées une à une (ADR 0001, section 3).
 *
 * <ul>
 *   <li>{@code numberOfInputValuesUsed="0"} : aucune donnée élémentaire, la valeur publiée (presque toujours 0) vaut
 *       {@code null} ;</li>
 *   <li>vitesse moyenne nulle ou négative : {@code null}. Un débit nul donne une vitesse indéfinie, et une vitesse nulle
 *       avec des véhicules comptés est impossible sur une période de 6 minutes ;</li>
 *   <li>débit nul avec des données élémentaires : conservé, c'est une route vide ;</li>
 *   <li>horodatage absent ou antérieur à 2000 (sentinelle {@code 1970-01-01} vue sur Traficolor) : rejet.</li>
 * </ul>
 */
public final class QtvNormalizer {

    static final Instant OLDEST_PLAUSIBLE = Instant.parse("2000-01-01T00:00:00Z");
    static final double MAX_PLAUSIBLE_SPEED_KMH = 250.0;
    static final int MAX_PLAUSIBLE_FLOW_VEH_PER_HOUR = 50_000;

    private QtvNormalizer() {
    }

    public sealed interface Outcome permits Accepted, Rejected {
    }

    public record Accepted(TrafficMeasurement measurement) implements Outcome {
    }

    public record Rejected(Rejection rejection) implements Outcome {
    }

    public static Outcome normalize(String sourceId, QtvDocument.SiteMeasurement m, int periodSeconds,
                                    Instant publishedAt, Instant collectedAt, String rawRecordId) {
        if (m.observedAt() == null) {
            return new Rejected(Rejection.measurement(sourceId, rawRecordId, "MISSING_OBSERVED_AT", "measurementTimeDefault"));
        }
        if (m.observedAt().isBefore(OLDEST_PLAUSIBLE)) {
            return new Rejected(Rejection.measurement(sourceId, rawRecordId, "IMPLAUSIBLE_OBSERVED_AT", "measurementTimeDefault"));
        }
        return new Accepted(new TrafficMeasurement(TrafficMeasurement.SCHEMA_VERSION,
                TrafficMeasurement.idOf(sourceId, m.siteId(), m.observedAt()), sourceId, rawRecordId, m.siteId(),
                m.observedAt(), periodSeconds, publishedAt, collectedAt, speed(m.speed()), flow(m.flow()),
                m.trafficStatus(), rawRecordId));
    }

    static Integer flow(QtvDocument.Value value) {
        if (value == null || isEmpty(value) || !Double.isFinite(value.value())
                || value.value() < 0 || value.value() > MAX_PLAUSIBLE_FLOW_VEH_PER_HOUR) {
            return null;
        }
        return (int) Math.round(value.value());
    }

    static Double speed(QtvDocument.Value value) {
        if (value == null || isEmpty(value) || !Double.isFinite(value.value())
                || value.value() <= 0 || value.value() > MAX_PLAUSIBLE_SPEED_KMH) {
            return null;
        }
        return value.value();
    }

    private static boolean isEmpty(QtvDocument.Value value) {
        return value.inputValuesUsed() != null && value.inputValuesUsed() == 0;
    }
}
