package fr.autoroutes.collector.google;

import fr.autoroutes.collector.google.GoogleDirectionsParser.CalibrationNeededException;
import fr.autoroutes.collector.google.GoogleDirectionsParser.RouteTraffic;
import fr.autoroutes.collector.google.GoogleDirectionsParser.UpstreamException;
import fr.autoroutes.collector.model.MeasurementSite;
import fr.autoroutes.collector.model.RawRecord;
import fr.autoroutes.collector.model.Rejection;
import fr.autoroutes.collector.model.TrafficEvent;
import fr.autoroutes.collector.model.TrafficMeasurement;
import fr.autoroutes.collector.source.FetchContext;
import fr.autoroutes.collector.source.FetchResult;
import fr.autoroutes.collector.source.SourceDescriptor;
import fr.autoroutes.collector.source.TrafficSourceConnector;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/**
 * Connecteur expérimental (désactivé par défaut) sondant un jeu de corridors autoroutiers concédés via
 * {@code /maps/preview/directions} (Vela SPEC 3.4). Publie une vitesse moyenne estimée ({@code speedKmh}) et un état
 * de trafic ({@code trafficStatus}), jamais de débit ({@code flowVehPerHour = null}).
 */
public class GoogleDirectionsConnector implements TrafficSourceConnector {

    private static final String REFERENCE_VERSION = "corridors-v1";

    private final GoogleDirectionsClient client;
    private final SourceDescriptor descriptor;
    private final List<GoogleCorridor> corridors;
    private final int periodSeconds;
    private final long requestDelayMs;
    private final JsonMapper json;
    private volatile boolean sitesPublished;

    public GoogleDirectionsConnector(GoogleDirectionsClient client, URI directionsUrl, Duration checkInterval,
                                     Duration requestDelay, JsonMapper json) {
        this(client, GoogleSources.directions(directionsUrl, checkInterval), GoogleCorridor.DEFAULT_CORRIDORS,
                checkInterval, requestDelay, json);
    }

    public GoogleDirectionsConnector(GoogleDirectionsClient client, SourceDescriptor descriptor,
                                     List<GoogleCorridor> corridors, Duration checkInterval, Duration requestDelay,
                                     JsonMapper json) {
        this.client = client;
        this.descriptor = descriptor;
        this.corridors = List.copyOf(corridors);
        this.periodSeconds = Math.toIntExact(Math.max(1L, checkInterval.toSeconds()));
        this.requestDelayMs = Math.max(0L, requestDelay.toMillis());
        this.json = json;
    }

    @Override
    public SourceDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public FetchResult fetch(FetchContext context) throws Exception {
        if (corridors.isEmpty()) {
            return FetchResult.nothingNew(() -> { });
        }
        Instant collectedAt = context.clock().instant();
        Instant observedAt = collectedAt.truncatedTo(ChronoUnit.SECONDS);

        var raw = new ArrayList<RawRecord>();
        var measurements = new ArrayList<TrafficMeasurement>();
        var rejections = new ArrayList<Rejection>();
        Exception lastFailure = null;

        for (int i = 0; i < corridors.size(); i++) {
            if (i > 0 && requestDelayMs > 0L) {
                Thread.sleep(requestDelayMs);
            }
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("Collecte google-directions interrompue");
            }
            var corridor = corridors.get(i);
            String recordId = corridor.id() + "@" + observedAt;
            try {
                List<RouteTraffic> routes = client.fetch(
                        corridor.originLat(), corridor.originLng(), corridor.destLat(), corridor.destLng());
                RouteTraffic primary = routes.getFirst();
                raw.add(new RawRecord(1, descriptor.id(), recordId, descriptor.url(), observedAt.toString(),
                        compactPayload(corridor, routes.size(), primary)));
                measurements.add(new TrafficMeasurement(
                        TrafficMeasurement.SCHEMA_VERSION,
                        TrafficMeasurement.idOf(descriptor.id(), corridor.id(), observedAt),
                        descriptor.id(),
                        corridor.id(),
                        corridor.id(),
                        observedAt,
                        periodSeconds,
                        collectedAt,
                        collectedAt,
                        primary.speedKmh(),
                        null,
                        primary.trafficStatus(),
                        recordId));
            } catch (UpstreamException e) {
                if (e.stopProbing()) {
                    throw e;
                }
                lastFailure = e;
                rejections.add(Rejection.measurement(descriptor.id(), recordId, "UPSTREAM: " + e.getMessage(),
                        "directions"));
            } catch (CalibrationNeededException e) {
                lastFailure = e;
                rejections.add(Rejection.measurement(descriptor.id(), recordId, "CALIBRATION_NEEDED: " + e.getMessage(),
                        "directions"));
            }
        }

        if (measurements.isEmpty()) {
            if (lastFailure != null) {
                throw new IOException("Aucun corridor Google Maps collecté : " + lastFailure.getMessage(), lastFailure);
            }
            throw new IOException("Aucun corridor Google Maps collecté");
        }

        List<MeasurementSite> sites = sitesPublished ? List.of() : buildSites();
        return new FetchResult(
                false,
                raw,
                measurements,
                List.<TrafficEvent>of(),
                List.of(),
                sites,
                rejections,
                () -> sitesPublished = true);
    }

    private List<MeasurementSite> buildSites() {
        var sites = new ArrayList<MeasurementSite>(corridors.size());
        for (var corridor : corridors) {
            sites.add(new MeasurementSite(
                    1,
                    descriptor.id(),
                    corridor.id(),
                    corridor.operator(),
                    corridor.roadRef(),
                    corridor.originName(),
                    null,
                    corridor.destName(),
                    null,
                    corridor.directionLabel(),
                    corridor.approxLengthMeters(),
                    null,
                    corridor.midpoint(),
                    null,
                    REFERENCE_VERSION));
        }
        return sites;
    }

    private String compactPayload(GoogleCorridor corridor, int routeCount, RouteTraffic primary) {
        var payload = new LinkedHashMap<String, Object>();
        payload.put("corridorId", corridor.id());
        payload.put("roadRef", corridor.roadRef());
        payload.put("operator", corridor.operator());
        payload.put("routeCount", routeCount);
        payload.put("summary", primary.summary());
        payload.put("distanceMeters", primary.distanceMeters());
        payload.put("typicalSeconds", primary.typicalSeconds());
        payload.put("trafficSeconds", primary.trafficSeconds());
        payload.put("live", primary.live());
        payload.put("speedKmh", primary.speedKmh());
        payload.put("trafficStatus", primary.trafficStatus());
        payload.put("spans", primary.spans());
        return json.writeValueAsString(payload);
    }
}
