package fr.autoroutes.collector.dir;

import fr.autoroutes.collector.datex.SituationParser;
import fr.autoroutes.collector.http.ConditionalFetcher;
import fr.autoroutes.collector.http.ConditionalFetcher.HttpStatusException;
import fr.autoroutes.collector.model.EventType;
import fr.autoroutes.collector.model.RawRecord;
import fr.autoroutes.collector.model.Rejection;
import fr.autoroutes.collector.model.TrafficEvent;
import fr.autoroutes.collector.source.FetchContext;
import fr.autoroutes.collector.source.FetchResult;
import fr.autoroutes.collector.source.SourceDescriptor;
import fr.autoroutes.collector.source.TrafficSourceConnector;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Événementiel DIR. L'agrégat {@code content.xml} (publié toutes les heures) donne l'état complet et sert à retirer
 * les situations closes ; les fichiers unitaires {@code N.xml}, numérotés et listés par {@code index.txt}, donnent les
 * mises à jour entre deux agrégats. Les unitaires restent en ligne environ 24 h : au-delà d'un écart de
 * {@code maxFilesPerPass}, la reprise passe par l'agrégat.
 */
public class DirEventsConnector implements TrafficSourceConnector {

    private final ConditionalFetcher fetcher;
    private final URI baseUrl;
    private final Duration snapshotInterval;
    private final int maxFilesPerPass;
    private final int startupBackfill;
    private final SourceDescriptor descriptor;

    private Long lastIndex;
    private Instant lastSnapshotAt;
    /** Situations connues et leur dernière mise à jour : une absence de l'agrégat ne retire que ce qu'il aurait dû voir. */
    private Map<String, Instant> known = Map.of();

    public DirEventsConnector(ConditionalFetcher fetcher, URI baseUrl, Duration snapshotInterval, int maxFilesPerPass,
                              int startupBackfill) {
        this.fetcher = fetcher;
        this.baseUrl = baseUrl;
        this.snapshotInterval = snapshotInterval;
        this.maxFilesPerPass = maxFilesPerPass;
        this.startupBackfill = startupBackfill;
        this.descriptor = DirSources.events(baseUrl);
    }

    @Override
    public SourceDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public FetchResult fetch(FetchContext context) throws Exception {
        var now = context.clock().instant();
        var index = Long.parseLong(fetcher.get(baseUrl.resolve("index.txt")).body().strip());
        var gapTooLarge = lastIndex != null && index - lastIndex > maxFilesPerPass;
        var snapshotDue = lastIndex == null || gapTooLarge || !now.isBefore(lastSnapshotAt.plus(snapshotInterval));

        var raw = new ArrayList<RawRecord>();
        var rejections = new ArrayList<Rejection>();
        var latest = new LinkedHashMap<String, TrafficEvent>();
        var commits = new ArrayList<ConditionalFetcher.Response>();
        var removed = new ArrayList<String>();
        var nextKnown = new HashMap<>(known);

        if (snapshotDue) {
            var content = fetcher.get(baseUrl.resolve("content.xml"));
            if (!content.notModified()) {
                commits.add(content);
                read(content, raw, rejections, latest);
                // L'agrégat a jusqu'à une heure de retard : une situation mise à jour après sa génération n'y figure pas
                // forcément, et ne doit pas être retirée pour autant.
                var generatedAt = HttpDates.parse(content.lastModified());
                known.forEach((id, updatedAt) -> {
                    if (!latest.containsKey(id) && generatedAt != null
                            && (updatedAt == null || updatedAt.isBefore(generatedAt))) {
                        removed.add(id);
                        nextKnown.remove(id);
                    }
                });
            }
        }
        // Au démarrage, l'agrégat date de l'heure pleine : les derniers unitaires couvrent l'écart.
        var from = lastIndex == null || gapTooLarge ? Math.max(1, index - startupBackfill + 1) : lastIndex + 1;
        for (var n = from; n <= index; n++) {
            try {
                read(fetcher.get(baseUrl.resolve(n + ".xml")), raw, rejections, latest);
            } catch (HttpStatusException e) {
                if (e.status() != 404) {
                    throw e;
                }
                // Numéro sauté ou déjà purgé : rien à lire, ce n'est pas une panne de la source.
            }
        }
        latest.values().forEach(e -> nextKnown.put(e.id(), e.updatedAt()));

        var events = List.copyOf(latest.values());
        var finalKnown = java.util.Collections.unmodifiableMap(nextKnown);
        var snapshotAt = snapshotDue ? now : lastSnapshotAt;
        Runnable acknowledge = () -> {
            commits.forEach(fetcher::commit);
            lastIndex = index;
            lastSnapshotAt = snapshotAt;
            known = finalKnown;
        };
        if (events.isEmpty() && removed.isEmpty() && rejections.isEmpty()) {
            return FetchResult.nothingNew(acknowledge);
        }
        return new FetchResult(false, raw, List.of(), events, removed, List.of(), rejections, acknowledge);
    }

    private void read(ConditionalFetcher.Response response, List<RawRecord> raw, List<Rejection> rejections,
                      LinkedHashMap<String, TrafficEvent> latest) {
        for (var entry : SituationParser.parse(response.body())) {
            var recordId = (entry.recordId() == null ? "?" : entry.recordId()) + "@" + response.uri().getPath()
                    .substring(response.uri().getPath().lastIndexOf('/') + 1);
            raw.add(new RawRecord(1, descriptor.id(), recordId, response.uri().toString(), response.lastModified(), entry.xml()));
            if (entry.situation() == null) {
                rejections.add(Rejection.event(descriptor.id(), recordId, entry.failure(), "situation"));
                continue;
            }
            var event = toEvent(entry.situation(), recordId, rejections);
            latest.merge(event.id(), event, (a, b) -> b.version() >= a.version() ? b : a);
        }
    }

    private TrafficEvent toEvent(SituationParser.Situation s, String recordId, List<Rejection> rejections) {
        var records = new ArrayList<TrafficEvent.Record>();
        for (var r : s.records()) {
            var type = EventType.of(r.datexType());
            if (type == EventType.OTHER) {
                // L'événement est publié quand même : le rejet signale seulement une classe à ajouter à la liste fermée.
                rejections.add(Rejection.event(descriptor.id(), recordId, "UNKNOWN_EVENT_TYPE " + r.datexType(),
                        "situationRecord.type"));
            }
            records.add(new TrafficEvent.Record(r.id(), r.version(), type, r.datexType(), r.validityStatus(),
                    r.startTime(), r.endTime(), r.locationType(), r.points(), r.roadNumber(), r.direction(), r.comments()));
        }
        return new TrafficEvent(1, descriptor.id() + ":" + s.id(), descriptor.id(), s.id(), s.version(), s.severity(),
                s.versionTime(), List.copyOf(records), recordId);
    }
}
