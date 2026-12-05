package fr.autoroutes.collector.dir;

import fr.autoroutes.collector.datex.MeasuredDataParser;
import fr.autoroutes.collector.datex.RefDirParser;
import fr.autoroutes.collector.http.ConditionalFetcher;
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
import java.util.ArrayList;
import java.util.List;

/**
 * QTV-DIR : vitesses et débits des stations DIR toutes les 6 minutes. {@code date.txt} (24 octets) est lu à chaque
 * passage ; le document (32 Ko compressé) et son référentiel ne sont demandés que lorsqu'il change. Le référentiel
 * partage le {@code Last-Modified} du document (inventaire, 1.1) : il est relu avec lui, et ses sites ne sont publiés
 * que s'il a changé.
 */
public class DirQtvConnector implements TrafficSourceConnector {

    static final int DEFAULT_PERIOD_SECONDS = 360;

    private final ConditionalFetcher fetcher;
    private final URI baseUrl;
    private final SourceDescriptor descriptor;
    private String lastDate;

    public DirQtvConnector(ConditionalFetcher fetcher, URI baseUrl) {
        this.fetcher = fetcher;
        this.baseUrl = baseUrl;
        this.descriptor = DirSources.qtv(baseUrl);
    }

    @Override
    public SourceDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public FetchResult fetch(FetchContext context) throws Exception {
        var date = fetcher.get(baseUrl.resolve("date.txt"));
        var dateText = date.notModified() ? lastDate : date.body().strip();
        if (dateText != null && dateText.equals(lastDate)) {
            return FetchResult.nothingNew(() -> fetcher.commit(date));
        }
        var document = fetcher.get(baseUrl.resolve("qtvDir.xml"));
        if (document.notModified()) {
            // date.txt a été publié avant qtvDir.xml : ne pas valider date.txt pour relire qtvDir.xml au passage suivant.
            return FetchResult.nothingNew(() -> { });
        }
        if (!MeasuredDataParser.isValidPublication(document.body())) {
            throw new IOException("Document QTV-DIR invalide (MeasuredDataPublication absente)");
        }
        var collectedAt = context.clock().instant();
        var publishedAt = HttpDates.parse(document.lastModified());
        var parsed = MeasuredDataParser.parse(document.body());
        if (parsed.entries().isEmpty()) {
            throw new IOException("Document QTV-DIR vide (0 siteMeasurements)");
        }
        var reference = fetcher.get(baseUrl.resolve("refDir.csv"));
        var rawPeriod = parsed.periodStart() != null && parsed.periodEnd() != null
                ? Duration.between(parsed.periodStart(), parsed.periodEnd()).toSeconds() : 0L;
        var period = rawPeriod > 0 && rawPeriod <= Integer.MAX_VALUE ? (int) rawPeriod : DEFAULT_PERIOD_SECONDS;

        var raw = new ArrayList<RawRecord>();
        var measurements = new ArrayList<TrafficMeasurement>();
        var rejections = new ArrayList<Rejection>();
        for (var entry : parsed.entries()) {
            var recordId = rawRecordId(entry.recordId(), parsed.periodEnd());
            raw.add(new RawRecord(1, descriptor.id(), recordId, document.uri().toString(), document.lastModified(), entry.xml()));
            if (entry.measurement() == null) {
                rejections.add(Rejection.measurement(descriptor.id(), recordId, entry.failure(), "siteMeasurements"));
                continue;
            }
            switch (QtvNormalizer.normalize(descriptor.id(), entry.measurement(), period, publishedAt, collectedAt, recordId)) {
                case QtvNormalizer.Accepted accepted -> measurements.add(accepted.measurement());
                case QtvNormalizer.Rejected rejected -> rejections.add(rejected.rejection());
            }
        }

        List<MeasurementSite> sites = List.of();
        if (!reference.notModified()) {
            var refs = RefDirParser.parse(descriptor.id(), reference.body(), reference.lastModified());
            sites = refs.sites();
            rejections.addAll(refs.rejections());
        }
        return new FetchResult(false, raw, measurements, List.<TrafficEvent>of(), List.of(), sites, rejections, () -> {
            fetcher.commit(date);
            fetcher.commit(document);
            fetcher.commit(reference);
            lastDate = dateText;
        });
    }

    /** Une station par période : l'identifiant reste unique dans {@code traffic-raw} et stable au rejeu. */
    static String rawRecordId(String siteId, java.time.Instant periodEnd) {
        return (siteId == null ? "?" : siteId) + "@" + (periodEnd == null ? "?" : periodEnd);
    }
}
