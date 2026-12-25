package fr.autoroutes.supervision.traffic;

import fr.autoroutes.supervision.SupervisionProperties;
import fr.autoroutes.supervision.assignment.AssignmentRunner;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/** Logique métier de lecture trafic : fraîcheur calculée à la lecture, filtres, couverture concédé/non-concédé et historique. */
@Service
class TrafficService {

    record BoundingBox(double west, double south, double east, double north) {
        boolean contains(Double lon, Double lat) {
            return lon != null && lat != null && lon >= west && lon <= east && lat >= south && lat <= north;
        }
    }

    private static final String STEP_6M = "PT6M";
    private static final String STEP_1H = "PT1H";

    private final TrafficRepository repository;
    private final SupervisionProperties properties;
    private final ObjectProvider<AssignmentRunner> assignmentRunner;
    private final Clock clock;

    TrafficService(TrafficRepository repository, SupervisionProperties properties,
                   ObjectProvider<AssignmentRunner> assignmentRunner, Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.assignmentRunner = assignmentRunner;
        this.clock = clock;
    }

    List<TrafficViews.MeasurementView> measurements(BoundingBox bbox, String road, String concession,
                                                    String direction, String sourceId,
                                                    boolean includeLowConfidence, boolean includeStale) {
        var now = clock.instant();
        var policy = freshnessPolicy();
        double minConfidence = properties.traffic().minConfidence();
        return repository.findLatestMeasurements(null).stream()
                .map(row -> toMeasurementView(row, minConfidence, policy, now))
                .filter(view -> includeLowConfidence || view.displayable())
                .filter(view -> includeStale || view.freshness() != TrafficFreshness.STALE)
                .filter(view -> bbox == null || bbox.contains(view.longitude(), view.latitude()))
                .filter(view -> matchesText(view.roadRef(), road))
                .filter(view -> matchesText(view.concessionId(), concession))
                .filter(view -> matchesText(view.direction(), direction))
                .filter(view -> matchesText(view.sourceId(), sourceId))
                .toList();
    }

    TrafficViews.SegmentTrafficView segment(String segmentId) {
        var now = clock.instant();
        var policy = freshnessPolicy();
        double minConfidence = properties.traffic().minConfidence();
        var views = repository.findLatestMeasurements(segmentId).stream()
                .map(row -> toMeasurementView(row, minConfidence, policy, now))
                .filter(TrafficViews.MeasurementView::displayable)
                .toList();
        if (!views.isEmpty()) {
            return new TrafficViews.SegmentTrafficView(segmentId, true, "COVERED", views);
        }
        int matched = repository.countSegmentMatches(segmentId, minConfidence);
        return new TrafficViews.SegmentTrafficView(segmentId, false, matched > 0 ? "NO_MEASUREMENT" : "UNCOVERED", List.of());
    }

    List<TrafficViews.EventView> events(BoundingBox bbox, String road, String sourceId, String severity, String type) {
        return repository.findEvents().stream()
                .filter(e -> matchesText(e.sourceId(), sourceId))
                .filter(e -> matchesText(e.severity(), severity))
                .filter(e -> road == null || hasMatchingRoad(e.records(), road))
                .filter(e -> type == null || hasMatchingType(e.records(), type))
                .filter(e -> bbox == null || hasPointInBox(e.records(), bbox))
                .toList();
    }

    List<TrafficViews.SourceView> sources() {
        var now = clock.instant();
        var grace = properties.traffic().sourceSilentAfter();
        return repository.findSources().stream().map(source -> source.staleIfSilent(now, grace)).toList();
    }

    TrafficViews.CoverageView coverage() {
        var now = clock.instant();
        var policy = freshnessPolicy();
        double minConfidence = properties.traffic().minConfidence();
        var rows = repository.findSiteCoverageRows();

        var conceded = aggregateNetwork(rows, "CONCEDED", minConfidence, policy, now);
        var nonConceded = aggregateNetwork(rows, SiteMatchCsvParser.NON_CONCEDED, minConfidence, policy, now);
        var assignment = assignmentRunner.getIfAvailable();
        Integer graphSegments = assignment == null ? null : assignment.segmentCount();
        return new TrafficViews.CoverageView(now, minConfidence, graphSegments, conceded, nonConceded);
    }

    TrafficViews.TrafficHistoryView history(String siteId, String segmentId, String sourceId,
                                            Instant from, Instant to, String step) {
        var now = clock.instant();
        var policy = freshnessPolicy();
        double minConfidence = properties.traffic().minConfidence();
        var siteIds = !isBlank(siteId)
                ? List.of(siteId)
                : repository.findSiteIdsForSegment(segmentId, minConfidence);
        var normalizedStep = step == null ? STEP_6M : step.strip().toUpperCase(Locale.ROOT);
        var points = STEP_1H.equals(normalizedStep)
                ? repository.findHistoryHour(siteIds, blankToNull(sourceId), from, to, policy, now)
                : repository.findHistory6Min(siteIds, blankToNull(sourceId), from, to, policy, now);
        return new TrafficViews.TrafficHistoryView(blankToNull(siteId), blankToNull(segmentId),
                blankToNull(sourceId), normalizedStep, from, to, points);
    }

    private TrafficViews.NetworkCoverage aggregateNetwork(List<TrafficRepository.SiteCoverageRow> rows, String network,
                                                          double minConfidence, TrafficFreshnessPolicy policy, Instant now) {
        int sitesTotal = 0;
        int sitesMatched = 0;
        int sitesDisplayable = 0;
        int sitesWithRecent = 0;
        var displayableSegments = new HashSet<String>();
        var coveredSegments = new HashSet<String>();

        for (var row : rows) {
            if (!network.equalsIgnoreCase(row.network())) {
                continue;
            }
            sitesTotal++;
            boolean matched = row.segmentId() != null && !row.segmentId().isBlank();
            boolean displayable = matched && row.matchConfidence() != null && row.matchConfidence() >= minConfidence;
            if (matched) {
                sitesMatched++;
            }
            if (displayable) {
                sitesDisplayable++;
                displayableSegments.add(row.segmentId());
            }
            if (row.observedAt() != null) {
                var freshness = policy.evaluate(row.observedAt(), row.periodSeconds(), now);
                if (freshness == TrafficFreshness.REALTIME || freshness == TrafficFreshness.RECENT) {
                    sitesWithRecent++;
                    if (displayable) {
                        coveredSegments.add(row.segmentId());
                    }
                }
            }
        }
        Double ratio = displayableSegments.isEmpty() ? 0.0 : (double) coveredSegments.size() / displayableSegments.size();
        return new TrafficViews.NetworkCoverage(sitesTotal, sitesMatched, sitesDisplayable,
                sitesWithRecent, coveredSegments.size(), ratio);
    }

    private TrafficFreshnessPolicy freshnessPolicy() {
        var cfg = properties.traffic();
        return new TrafficFreshnessPolicy(cfg.defaultPeriod(), cfg.realtimeMargin());
    }

    private static TrafficViews.MeasurementView toMeasurementView(TrafficRepository.LatestMeasurementRow row,
                                                                   double minConfidence,
                                                                   TrafficFreshnessPolicy policy, Instant now) {
        boolean displayable = row.segmentId() != null && !row.segmentId().isBlank()
                && row.matchConfidence() != null && row.matchConfidence() >= minConfidence;
        var freshness = policy.evaluate(row.observedAt(), row.periodSeconds(), now);
        return new TrafficViews.MeasurementView(
                row.id(), row.sourceId(), row.siteId(), row.operator(), row.roadRef(), row.direction(),
                row.latitude(), row.longitude(), row.segmentId(), row.concessionId(), row.network(),
                row.matchMethod(), row.matchConfidence(), displayable,
                row.observedAt(), row.publishedAt(), row.collectedAt(), row.periodSeconds(),
                freshness, row.speedKmh(), row.flowVehPerHour(), row.trafficStatus(), "OBSERVED");
    }

    private static boolean hasMatchingRoad(List<TrafficPayloads.EventRecordPayload> records, String road) {
        return records != null && records.stream().anyMatch(r -> matchesText(r.roadRef(), road));
    }

    private static boolean hasMatchingType(List<TrafficPayloads.EventRecordPayload> records, String type) {
        return records != null && records.stream().anyMatch(r -> matchesText(r.type(), type));
    }

    private static boolean hasPointInBox(List<TrafficPayloads.EventRecordPayload> records, BoundingBox bbox) {
        if (records == null) {
            return false;
        }
        for (var r : records) {
            if (r.points() == null) {
                continue;
            }
            for (var p : r.points()) {
                if (bbox.contains(p.longitude(), p.latitude())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesText(String actual, String filter) {
        if (filter == null || filter.isBlank()) {
            return true;
        }
        return actual != null && actual.equalsIgnoreCase(filter.strip());
    }

    private static String blankToNull(String value) {
        return isBlank(value) ? null : value.strip();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
