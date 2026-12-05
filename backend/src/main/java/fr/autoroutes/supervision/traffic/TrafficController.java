package fr.autoroutes.supervision.traffic;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** API REST du module trafic routier multi-sources ({@code /api/v1/traffic/*}). */
@RestController
@RequestMapping("/api/v1/traffic")
class TrafficController {

    private static final Duration MAX_SPAN_6M = Duration.ofDays(31);
    private static final Duration MAX_SPAN_1H = Duration.ofDays(731);

    private final TrafficService service;

    TrafficController(TrafficService service) {
        this.service = service;
    }

    @GetMapping("/measurements")
    List<TrafficViews.MeasurementView> measurements(
            @RequestParam(required = false) String bbox,
            @RequestParam(required = false) String road,
            @RequestParam(required = false) String concession,
            @RequestParam(required = false) String direction,
            @RequestParam(required = false) String source,
            @RequestParam(defaultValue = "false") boolean includeLowConfidence,
            @RequestParam(defaultValue = "true") boolean includeStale) {
        return service.measurements(parseBbox(bbox), road, concession, direction, source, includeLowConfidence, includeStale);
    }

    @GetMapping("/segments/{id}")
    TrafficViews.SegmentTrafficView segment(@PathVariable String id) {
        if (id == null || id.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identifiant de tronçon requis");
        }
        return service.segment(id);
    }

    @GetMapping("/events")
    List<TrafficViews.EventView> events(
            @RequestParam(required = false) String bbox,
            @RequestParam(required = false) String road,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String type) {
        return service.events(parseBbox(bbox), road, source, severity, type);
    }

    @GetMapping("/sources")
    List<TrafficViews.SourceView> sources() {
        return service.sources();
    }

    @GetMapping("/coverage")
    TrafficViews.CoverageView coverage() {
        return service.coverage();
    }

    @GetMapping("/history")
    TrafficViews.TrafficHistoryView history(
            @RequestParam(required = false) String siteId,
            @RequestParam(required = false) String segmentId,
            @RequestParam(required = false) String sourceId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "PT6M") String step) {
        if ((siteId == null || siteId.isBlank()) && (segmentId == null || segmentId.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "siteId ou segmentId requis");
        }
        if (!from.isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La borne from doit précéder to");
        }
        var normalizedStep = step.strip().toUpperCase(Locale.ROOT);
        if (!"PT6M".equals(normalizedStep) && !"PT1H".equals(normalizedStep)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Pas supporté : PT6M ou PT1H (reçu : " + step + ")");
        }
        var maxSpan = "PT1H".equals(normalizedStep) ? MAX_SPAN_1H : MAX_SPAN_6M;
        if (Duration.between(from, to).compareTo(maxSpan) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Plage maximale dépassée pour " + normalizedStep);
        }
        return service.history(siteId, segmentId, sourceId, from, to, normalizedStep);
    }

    static TrafficService.BoundingBox parseBbox(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        var parts = raw.split(",");
        if (parts.length != 4) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bbox invalide : attendu west,south,east,north");
        }
        try {
            double west = Double.parseDouble(parts[0].strip());
            double south = Double.parseDouble(parts[1].strip());
            double east = Double.parseDouble(parts[2].strip());
            double north = Double.parseDouble(parts[3].strip());
            if (!Double.isFinite(west) || !Double.isFinite(south) || !Double.isFinite(east) || !Double.isFinite(north)
                    || west > east || south > north) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bbox incohérente : " + raw);
            }
            return new TrafficService.BoundingBox(west, south, east, north);
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bbox non numérique : " + raw);
        }
    }
}
