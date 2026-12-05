package fr.autoroutes.collector.dir;

import fr.autoroutes.collector.datex.MeasuredDataParser;
import fr.autoroutes.collector.http.ConditionalFetcher;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Traficolor DIR : états de trafic ({@code TrafficStatus}) publiés par agglomération sous forme de fichiers datés
 * {@code <agglomération>_DataTRT_AAAAMMJJ_hhmmss.xml} dans un index HTML Apache (inventaire, 1.3).
 */
public class DirTraficolorConnector implements TrafficSourceConnector {

    private static final Pattern DATA_TRT_LINK = Pattern.compile(
            "href\\s*=\\s*[\"']([A-Za-z0-9._-]+_DataTRT_(\\d{8}_\\d{6})\\.xml)[\"']", Pattern.CASE_INSENSITIVE);

    private final ConditionalFetcher fetcher;
    private final SourceDescriptor descriptor;
    private final URI baseUrl;
    private final int periodSeconds;
    private String lastFile;

    public DirTraficolorConnector(ConditionalFetcher fetcher, URI baseUrl, Duration period) {
        this(fetcher, DirSources.traficolor(baseUrl, period), baseUrl, period);
    }

    public DirTraficolorConnector(ConditionalFetcher fetcher, SourceDescriptor descriptor, URI baseUrl,
                                  Duration period) {
        this.fetcher = fetcher;
        this.descriptor = descriptor;
        this.baseUrl = baseUrl;
        this.periodSeconds = Math.toIntExact(Math.max(1L, period.toSeconds()));
    }

    @Override
    public SourceDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public FetchResult fetch(FetchContext context) throws Exception {
        var index = fetcher.get(baseUrl);
        if (index.notModified()) {
            return FetchResult.nothingNew(() -> { });
        }
        var latest = latestFile(index.body());
        if (latest == null) {
            throw new IOException("Index Traficolor sans fichier *_DataTRT_*.xml sur " + baseUrl);
        }
        if (latest.equals(lastFile)) {
            return FetchResult.nothingNew(() -> fetcher.commit(index));
        }
        var document = fetcher.get(baseUrl.resolve(latest));
        if (document.notModified()) {
            return FetchResult.nothingNew(() -> { });
        }
        if (!MeasuredDataParser.isValidPublication(document.body())) {
            throw new IOException("Document Traficolor invalide (MeasuredDataPublication absente)");
        }
        var collectedAt = context.clock().instant();
        var publishedAt = HttpDates.parse(document.lastModified());
        var parsed = MeasuredDataParser.parse(document.body());
        if (parsed.entries().isEmpty()) {
            throw new IOException("Document Traficolor vide (0 siteMeasurements)");
        }

        var raw = new ArrayList<RawRecord>();
        var measurements = new ArrayList<TrafficMeasurement>();
        var rejections = new ArrayList<Rejection>();
        for (var entry : parsed.entries()) {
            var observedAt = entry.measurement() == null ? null : entry.measurement().observedAt();
            var recordId = rawRecordId(entry.recordId(), observedAt, latest);
            raw.add(new RawRecord(1, descriptor.id(), recordId, document.uri().toString(), document.lastModified(),
                    entry.xml()));
            if (entry.measurement() == null) {
                rejections.add(Rejection.measurement(descriptor.id(), recordId, entry.failure(), "siteMeasurements"));
                continue;
            }
            switch (QtvNormalizer.normalize(descriptor.id(), entry.measurement(), periodSeconds, publishedAt,
                    collectedAt, recordId)) {
                case QtvNormalizer.Accepted accepted -> measurements.add(accepted.measurement());
                case QtvNormalizer.Rejected rejected -> rejections.add(rejected.rejection());
            }
        }

        // Ne pas retenir l'URL horodatée du document dans ConditionalFetcher : elle est immuable et ne sert qu'une fois.
        return new FetchResult(false, raw, measurements, List.<TrafficEvent>of(), List.of(), List.of(), rejections,
                () -> {
                    fetcher.commit(index);
                    lastFile = latest;
                });
    }

    /** Sélectionne le lien sûr dont l'horodatage {@code AAAAMMJJ_hhmmss} est le plus récent dans l'index HTML Apache. */
    static String latestFile(String html) {
        if (html == null || html.isEmpty()) {
            return null;
        }
        var matcher = DATA_TRT_LINK.matcher(html);
        Candidate best = null;
        var comparator = Comparator.comparing(Candidate::timestamp).thenComparing(Candidate::filename);
        while (matcher.find()) {
            var filename = matcher.group(1);
            var timestamp = matcher.group(2);
            if (filename.contains("..") || filename.contains("/") || filename.contains("\\")) {
                continue;
            }
            var candidate = new Candidate(filename, timestamp);
            if (best == null || comparator.compare(candidate, best) > 0) {
                best = candidate;
            }
        }
        return best == null ? null : best.filename();
    }

    static String rawRecordId(String siteId, Instant observedAt, String latestFile) {
        return (siteId == null ? "?" : siteId) + "@" + (observedAt != null ? observedAt : latestFile);
    }

    private record Candidate(String filename, String timestamp) {
    }
}
