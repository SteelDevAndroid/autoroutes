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
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Événementiel DIR. L'agrégat {@code content.xml} (publié toutes les heures) donne l'état complet et sert à retirer
 * les situations closes ; les fichiers unitaires {@code N.xml}, numérotés et listés par {@code index.txt}, donnent les
 * mises à jour entre deux agrégats. Les unitaires restent en ligne environ 24 h : au-delà d'un écart de
 * {@code maxFilesPerPass} (ou en cas de régression d'index), la reprise passe par l'agrégat.
 */
public class DirEventsConnector implements TrafficSourceConnector {

    private final ConditionalFetcher fetcher;
    private final URI baseUrl;
    private final Duration snapshotInterval;
    private final int maxFilesPerPass;
    private final int startupBackfill;
    private final Supplier<Map<String, Instant>> initialKnownLoader;
    private final SourceDescriptor descriptor;

    private Long lastIndex;
    private Instant lastSnapshotAt;
    /** Situations connues et leur dernière mise à jour : une absence de l'agrégat ne retire que ce qu'il aurait dû voir. */
    private Map<String, Instant> known = Map.of();

    public DirEventsConnector(ConditionalFetcher fetcher, URI baseUrl, Duration snapshotInterval, int maxFilesPerPass,
                              int startupBackfill) {
        this(fetcher, baseUrl, snapshotInterval, maxFilesPerPass, startupBackfill, Map::of);
    }

    public DirEventsConnector(ConditionalFetcher fetcher, URI baseUrl, Duration snapshotInterval, int maxFilesPerPass,
                              int startupBackfill, Supplier<Map<String, Instant>> initialKnownLoader) {
        this(fetcher, DirSources.events(baseUrl), baseUrl, snapshotInterval, maxFilesPerPass, startupBackfill,
                initialKnownLoader);
    }

    public DirEventsConnector(ConditionalFetcher fetcher, SourceDescriptor descriptor, URI baseUrl,
                              Duration snapshotInterval, int maxFilesPerPass, int startupBackfill,
                              Supplier<Map<String, Instant>> initialKnownLoader) {
        this.fetcher = fetcher;
        this.baseUrl = baseUrl;
        this.snapshotInterval = snapshotInterval;
        this.maxFilesPerPass = maxFilesPerPass;
        this.startupBackfill = startupBackfill;
        this.initialKnownLoader = initialKnownLoader;
        this.descriptor = descriptor;
    }

    @Override
    public SourceDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public FetchResult fetch(FetchContext context) throws Exception {
        var now = context.clock().instant();
        var index = parseIndex(fetcher.get(baseUrl.resolve("index.txt")).body().strip());
        var indexRegressed = lastIndex != null && index < lastIndex;
        var gapTooLarge = lastIndex != null && (index - lastIndex > maxFilesPerPass || indexRegressed);
        var isBackfill = lastIndex == null || gapTooLarge;
        var snapshotDue = isBackfill || lastSnapshotAt == null || !now.isBefore(lastSnapshotAt.plus(snapshotInterval));

        var baseKnown = lastIndex == null ? initialKnownLoader.get() : known;
        var nextKnown = new HashMap<>(baseKnown);
        var raw = new ArrayList<RawRecord>();
        var rejections = new ArrayList<Rejection>();
        var latest = new LinkedHashMap<String, TrafficEvent>();
        var commits = new ArrayList<ConditionalFetcher.Response>();
        var removedSet = new LinkedHashSet<String>();
        var snapshotIds = new HashSet<String>();
        var closedVersions = new HashMap<String, Integer>();
        boolean snapshotRead = false;
        Instant effectiveGeneratedAt = null;

        if (snapshotDue) {
            var content = fetcher.get(baseUrl.resolve("content.xml"));
            if (!content.notModified()) {
                if (!SituationParser.isValidPublication(content.body())) {
                    throw new IOException("Agrégat content.xml invalide (SituationPublication absente)");
                }
                snapshotRead = true;
                commits.add(content);
                read(content, raw, rejections, latest, removedSet, nextKnown, snapshotIds, closedVersions, true, false, null);
                // L'agrégat a jusqu'à une heure de retard : une situation mise à jour après sa génération n'y figure pas
                // forcément, et ne doit pas être retirée pour autant.
                var parsedGeneratedAt = HttpDates.parse(content.lastModified());
                effectiveGeneratedAt = parsedGeneratedAt != null ? parsedGeneratedAt : fallbackGeneratedAt(latest, now);
                final var generatedAt = effectiveGeneratedAt;
                baseKnown.forEach((id, updatedAt) -> {
                    if (!latest.containsKey(id) && (updatedAt == null || updatedAt.isBefore(generatedAt))) {
                        removedSet.add(id);
                        nextKnown.remove(id);
                    }
                });
            }
        }
        // Au démarrage, l'agrégat date de l'heure pleine : les derniers unitaires couvrent l'écart.
        var from = isBackfill ? Math.max(1, index - startupBackfill + 1) : lastIndex + 1;
        for (var n = from; n <= index; n++) {
            try {
                var response = fetcher.get(baseUrl.resolve(n + ".xml"));
                if (!SituationParser.isValidPublication(response.body())) {
                    rejections.add(Rejection.event(descriptor.id(), n + ".xml",
                            "INVALID_UNITARY_PUBLICATION", "SituationPublication"));
                    continue;
                }
                read(response, raw, rejections, latest, removedSet, nextKnown, snapshotIds, closedVersions,
                        false, isBackfill, effectiveGeneratedAt);
            } catch (HttpStatusException e) {
                if (e.status() != 404) {
                    throw e;
                }
                // Numéro sauté ou déjà purgé : rien à lire, ce n'est pas une panne de la source.
            }
        }
        latest.values().forEach(e -> nextKnown.put(e.id(), e.updatedAt()));
        removedSet.removeAll(latest.keySet());

        var events = List.copyOf(latest.values());
        var removed = List.copyOf(removedSet);
        var finalKnown = java.util.Collections.unmodifiableMap(nextKnown);
        var snapshotAt = snapshotRead ? now : lastSnapshotAt;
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

    private static long parseIndex(String text) throws IOException {
        try {
            long index = Long.parseLong(text);
            if (index < 0 || index >= Long.MAX_VALUE) {
                throw new IOException("index.txt hors bornes : " + index);
            }
            return index;
        } catch (NumberFormatException e) {
            throw new IOException("index.txt illisible : " + text, e);
        }
    }

    private Instant fallbackGeneratedAt(Map<String, TrafficEvent> latest, Instant now) {
        Instant maxUpdatedAt = null;
        for (var event : latest.values()) {
            if (event.updatedAt() != null && (maxUpdatedAt == null || event.updatedAt().isAfter(maxUpdatedAt))) {
                maxUpdatedAt = event.updatedAt();
            }
        }
        return maxUpdatedAt != null ? maxUpdatedAt : now.minus(snapshotInterval);
    }

    private void read(ConditionalFetcher.Response response, List<RawRecord> raw, List<Rejection> rejections,
                      LinkedHashMap<String, TrafficEvent> latest, Set<String> removedSet,
                      Map<String, Instant> nextKnown, Set<String> snapshotIds,
                      Map<String, Integer> closedVersions, boolean fromSnapshot, boolean isBackfill,
                      Instant generatedAt) {
        for (var entry : SituationParser.parse(response.body())) {
            var recordId = (entry.recordId() == null ? "?" : entry.recordId()) + "@" + response.uri().getPath()
                    .substring(response.uri().getPath().lastIndexOf('/') + 1);
            raw.add(new RawRecord(1, descriptor.id(), recordId, response.uri().toString(), response.lastModified(), entry.xml()));
            if (entry.situation() == null) {
                rejections.add(Rejection.event(descriptor.id(), recordId, entry.failure(), "situation"));
                continue;
            }
            var s = entry.situation();
            var id = descriptor.id() + ":" + s.id();
            if (s.isClosed()) {
                closedVersions.merge(id, s.version(), Math::max);
                var existing = latest.get(id);
                if (existing == null || existing.version() <= s.version()) {
                    if (existing != null) {
                        latest.remove(id);
                    }
                    nextKnown.remove(id);
                    removedSet.add(id);
                }
                continue;
            }
            if (isBackfill && generatedAt != null && !snapshotIds.contains(id)
                    && (s.versionTime() == null || !s.versionTime().isAfter(generatedAt))) {
                // Déjà absente de l'agrégat postérieur : ne pas ressusciter une situation close pendant l'heure écoulée.
                continue;
            }
            if (closedVersions.getOrDefault(id, -1) >= s.version()) {
                continue;
            }
            if (fromSnapshot) {
                snapshotIds.add(id);
            }
            var event = toEvent(s, recordId, rejections);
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
                    r.startTime(), r.endTime(), r.locationType(), r.points(), r.roadNumber(), r.prRef(),
                    r.direction(), r.comments()));
        }
        return new TrafficEvent(1, descriptor.id() + ":" + s.id(), descriptor.id(), s.id(), s.version(), s.severity(),
                s.versionTime(), List.copyOf(records), recordId);
    }
}
