package fr.autoroutes.supervision.traffic;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** Payloads JSON lus depuis les topics Kafka produits par {@code collector} (ADR 0001, schéma v1). */
final class TrafficPayloads {

    private TrafficPayloads() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record MeasurementPayload(
            int schemaVersion,
            String id,
            String sourceId,
            String sourceRecordId,
            String measurementSiteId,
            Instant observedAt,
            int periodSeconds,
            Instant publishedAt,
            Instant collectedAt,
            Double speedKmh,
            Integer flowVehPerHour,
            String trafficStatus,
            String rawRecordId) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EventPayload(
            int schemaVersion,
            String id,
            String sourceId,
            String externalId,
            int version,
            String severity,
            Instant updatedAt,
            List<EventRecordPayload> records,
            String rawRecordId) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EventRecordPayload(
            String externalId,
            int version,
            String type,
            String datexType,
            String status,
            Instant startedAt,
            Instant expectedEndAt,
            String locationType,
            List<Position> points,
            String roadRef,
            String prRef,
            String direction,
            List<String> descriptions) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SitePayload(
            int schemaVersion,
            String sourceId,
            String siteId,
            String operator,
            String roadRef,
            String prStart,
            Integer prStartOffsetM,
            String prEnd,
            Integer prEndOffsetM,
            String direction,
            Integer lengthM,
            Integer lanes,
            Position position,
            String trafficolorCode,
            String referenceVersion) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Position(double latitude, double longitude) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SourceHealthPayload(
            int schemaVersion,
            SourceDescriptorPayload source,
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
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SourceDescriptorPayload(
            String id,
            String provider,
            String url,
            String licence,
            String attribution,
            String formatVersion,
            String network,
            Duration publicationPeriod,
            Duration retentionAllowed) {
    }

    record SiteMatch(
            String sourceId,
            String siteId,
            String operator,
            String axis,
            String segmentId,
            String concessionId,
            String network,
            String matchMethod,
            String reason,
            Double matchConfidence,
            Double distanceM,
            Double offsetM,
            String graphVersion,
            String refVersion) {
    }
}
