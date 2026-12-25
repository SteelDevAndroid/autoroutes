package fr.autoroutes.supervision.traffic;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** DTOs JSON exposés sur {@code /api/v1/traffic/*} et sur le flux SSE. Les valeurs absentes restent {@code null}. */
final class TrafficViews {

    private TrafficViews() {
    }

    /** Mesure enrichie des métadonnées de site et de rattachement ; aucune valeur absente n'est convertie en zéro. */
    record MeasurementView(
            String id,
            String sourceId,
            String siteId,
            String operator,
            String roadRef,
            String direction,
            Double latitude,
            Double longitude,
            String segmentId,
            String concessionId,
            String network,
            String matchMethod,
            Double matchConfidence,
            boolean displayable,
            Instant observedAt,
            Instant publishedAt,
            Instant collectedAt,
            int periodSeconds,
            TrafficFreshness freshness,
            Double speedKmh,
            Integer flowVehPerHour,
            String trafficStatus,
            String nature) {
    }

    record SegmentTrafficView(
            String segmentId,
            boolean covered,
            String reason,
            List<MeasurementView> measurements) {
    }

    record EventView(
            String id,
            String sourceId,
            String externalId,
            int version,
            String severity,
            Instant updatedAt,
            List<TrafficPayloads.EventRecordPayload> records,
            String rawRecordId) {
    }

    record SourceView(
            String id,
            String provider,
            String url,
            String licence,
            String attribution,
            String formatVersion,
            String network,
            long publicationPeriodSeconds,
            Long retentionAllowedSeconds,
            String status,
            Instant lastAttemptAt,
            Instant lastSuccessAt,
            Instant lastDataAt,
            Instant lastObservedAt,
            Instant lastErrorAt,
            String lastError,
            int consecutiveFailures,
            Instant nextAttemptAt,
            int lastRecordCount,
            Long lastLatencyMs) {

        /**
         * Le collecteur publie sa santé à chaque passage et annonce le suivant. Passé ce rendez-vous et la marge, il est
         * arrêté ou coupé de Kafka : son dernier statut ne vaut plus et la source devient {@code STALE}. Une source
         * désactivée n'est annoncée qu'au démarrage, son silence est normal.
         */
        SourceView staleIfSilent(Instant now, Duration grace) {
            var expectedAt = nextAttemptAt != null ? nextAttemptAt : lastAttemptAt;
            if ("DISABLED".equals(status) || expectedAt == null || !now.isAfter(expectedAt.plus(grace))) {
                return this;
            }
            return new SourceView(id, provider, url, licence, attribution, formatVersion, network,
                    publicationPeriodSeconds, retentionAllowedSeconds, "STALE", lastAttemptAt, lastSuccessAt, lastDataAt,
                    lastObservedAt, lastErrorAt, lastError, consecutiveFailures, nextAttemptAt, lastRecordCount,
                    lastLatencyMs);
        }
    }

    record NetworkCoverage(
            int sitesTotal,
            int sitesMatched,
            int sitesDisplayable,
            int sitesWithRecentMeasurement,
            int coveredSegments,
            Double recentSegmentRatio) {
    }

    record CoverageView(
            Instant evaluatedAt,
            double minConfidence,
            Integer graphSegments,
            NetworkCoverage conceded,
            NetworkCoverage nonConceded) {
    }

    record HistoryPointView(
            Instant bucket,
            Double speedKmh,
            Double flowVehPerHour,
            int sampleCount,
            TrafficFreshness freshness,
            String nature) {
    }

    record TrafficHistoryView(
            String siteId,
            String segmentId,
            String sourceId,
            String step,
            Instant from,
            Instant to,
            List<HistoryPointView> points) {
    }

    record MeasurementDelta(
            String id,
            String sourceId,
            String siteId,
            Instant observedAt,
            int periodSeconds,
            Double speedKmh,
            Integer flowVehPerHour,
            String trafficStatus,
            String nature) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record EventDelta(
            String id,
            String sourceId,
            Boolean removed,
            EventView event) {
    }
}
