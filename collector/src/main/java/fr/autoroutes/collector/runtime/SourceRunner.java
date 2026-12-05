package fr.autoroutes.collector.runtime;

import fr.autoroutes.collector.CollectorProperties;
import fr.autoroutes.collector.model.SourceHealth;
import fr.autoroutes.collector.model.SourceHealth.Status;
import fr.autoroutes.collector.publish.TrafficPublisher;
import fr.autoroutes.collector.source.FetchContext;
import fr.autoroutes.collector.source.FetchResult;
import fr.autoroutes.collector.source.TrafficSourceConnector;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Cadre de collecte d'une source : intervalle, nouvelles tentatives à délai croissant, suspension après N échecs,
 * détection de flux figé ({@code STALE}) et métriques. Ces règles sont ici et non dans les connecteurs, pour qu'elles
 * valent pour toute source. Un runner n'est jamais appelé en parallèle avec lui-même.
 */
public class SourceRunner {

    private static final Logger LOG = LoggerFactory.getLogger(SourceRunner.class);

    private final TrafficSourceConnector connector;
    private final TrafficPublisher publisher;
    private final Duration interval;
    private final CollectorProperties.Failure failure;
    private final Clock clock;
    private final Duration staleAfter;
    private final MeterRegistry meters;
    private final Instant startedAt;
    private final Map<String, Counter> recordCounters = new ConcurrentHashMap<>();
    private final Object runLock = new Object();

    private volatile Instant nextAttemptAt;
    private volatile SourceHealth snapshot;
    private Instant lastAttemptAt;
    private Instant lastSuccessAt;
    private Instant lastDataAt;
    private Instant lastObservedAt;
    private Instant lastErrorAt;
    private String lastError;
    private int consecutiveFailures;
    private int lastRecordCount;
    private Long lastLatencyMs;
    private Status status = Status.ACTIVE;

    public SourceRunner(TrafficSourceConnector connector, TrafficPublisher publisher, Duration interval,
                        CollectorProperties.Failure failure, Clock clock) {
        this(connector, publisher, interval, failure, clock,
                connector.descriptor().publicationPeriod().multipliedBy(5), new SimpleMeterRegistry());
    }

    public SourceRunner(TrafficSourceConnector connector, TrafficPublisher publisher, Duration interval,
                        CollectorProperties.Failure failure, Clock clock, Duration staleAfter, MeterRegistry meters) {
        this.connector = connector;
        this.publisher = publisher;
        this.interval = interval;
        this.failure = failure;
        this.clock = clock;
        this.staleAfter = staleAfter;
        this.meters = meters;
        this.startedAt = clock.instant();
        this.nextAttemptAt = this.startedAt;
        this.snapshot = buildHealth();
        registerMeters(connector.descriptor().id());
    }

    private void registerMeters(String sourceId) {
        var tags = Tags.of("source", sourceId);
        meters.gauge("traffic.collector.source.status", tags, this, r -> statusCode(r.health().status()));
        meters.gauge("traffic.collector.source.consecutive.failures", tags, this, r -> r.health().consecutiveFailures());
        meters.gauge("traffic.collector.source.last.success.epoch.seconds", tags, this,
                r -> epochSeconds(r.health().lastSuccessAt()));
        meters.gauge("traffic.collector.source.last.data.epoch.seconds", tags, this,
                r -> epochSeconds(r.health().lastDataAt()));
        meters.gauge("traffic.collector.source.last.observed.epoch.seconds", tags, this,
                r -> epochSeconds(r.health().lastObservedAt()));
    }

    public static int statusCode(Status status) {
        return switch (status) {
            case ACTIVE -> 0;
            case STALE -> 1;
            case ERROR -> 2;
            case SUSPENDED -> 3;
            case DISABLED -> 4;
        };
    }

    private static double epochSeconds(Instant instant) {
        return instant == null ? 0.0 : (double) instant.getEpochSecond();
    }

    public String sourceId() {
        return connector.descriptor().id();
    }

    public boolean isDue() {
        return !clock.instant().isBefore(nextAttemptAt);
    }

    /** Un passage complet : collecte, publication, santé. Ne lève jamais : une source en panne n'arrête pas les autres. */
    public void runOnce() {
        synchronized (runLock) {
            var started = clock.instant();
            lastAttemptAt = started;
            snapshot = buildHealth();
            var outcome = "error";
            try {
                var result = connector.fetch(new FetchContext(clock));
                if (!result.unchanged()) {
                    publisher.publish(connector.descriptor(), result);
                    lastRecordCount = result.recordCount();
                    recordCounts(result);
                    outcome = "data";
                } else {
                    outcome = "unchanged";
                }
                result.acknowledge().run();
                lastSuccessAt = clock.instant();
                if (!result.unchanged()) {
                    lastDataAt = lastSuccessAt;
                }
                var observed = result.latestObservedAt();
                if (observed != null && (lastObservedAt == null || observed.isAfter(lastObservedAt))) {
                    lastObservedAt = observed;
                }
                lastLatencyMs = Duration.between(started, lastSuccessAt).toMillis();
                consecutiveFailures = 0;
                status = isStale(result, lastSuccessAt) ? Status.STALE : Status.ACTIVE;
                nextAttemptAt = started.plus(interval);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                recordFailure(e);
            } catch (Exception e) {
                recordFailure(e);
            } finally {
                snapshot = buildHealth();
                var finished = clock.instant();
                var duration = Duration.between(started, finished);
                if (!duration.isNegative()) {
                    meters.timer("traffic.collector.fetch.duration", "source", sourceId(), "outcome", outcome).record(duration);
                }
            }
            publishHealth();
        }
    }

    private boolean isStale(FetchResult result, Instant now) {
        var freshnessRef = lastDataAt != null ? lastDataAt : startedAt;
        var dataStale = Duration.between(freshnessRef, now).compareTo(staleAfter) > 0;
        var observedStale = !result.measurements().isEmpty() && lastObservedAt != null
                && Duration.between(lastObservedAt, now).compareTo(staleAfter) > 0;
        return dataStale || observedStale;
    }

    private void recordCounts(FetchResult result) {
        recordCount("measurement", result.measurements().size());
        recordCount("event", result.events().size());
        recordCount("site", result.sites().size());
        recordCount("removed", result.removedEventIds().size());
        recordCount("rejection", result.rejections().size());
    }

    private void recordCount(String kind, int count) {
        if (count > 0) {
            recordCounters.computeIfAbsent(kind,
                    k -> meters.counter("traffic.collector.records", "source", sourceId(), "kind", k)).increment(count);
        }
    }

    private void recordFailure(Exception e) {
        consecutiveFailures++;
        lastErrorAt = clock.instant();
        // Le message d'exception suffit au diagnostic ; jamais l'URL avec identifiants ni le corps reçu.
        lastError = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
        if (consecutiveFailures >= failure.maxConsecutive()) {
            status = Status.SUSPENDED;
            // Le compteur n'est pas remis à zéro : un nouvel échec après la suspension suspend à nouveau.
            nextAttemptAt = lastErrorAt.plus(failure.suspension());
            LOG.warn("Source {} suspendue jusqu'à {} après {} échecs : {}", sourceId(), nextAttemptAt,
                    failure.maxConsecutive(), lastError);
        } else {
            status = Status.ERROR;
            var backoff = failure.initialBackoff().multipliedBy(1L << Math.min(consecutiveFailures - 1, 20));
            nextAttemptAt = lastErrorAt.plus(backoff.compareTo(failure.maxBackoff()) > 0 ? failure.maxBackoff() : backoff);
            LOG.warn("Source {} en erreur ({} échec(s)), nouvel essai à {} : {}", sourceId(), consecutiveFailures,
                    nextAttemptAt, lastError);
        }
    }

    public SourceHealth health() {
        return snapshot;
    }

    private SourceHealth buildHealth() {
        return new SourceHealth(1, connector.descriptor(), status, lastAttemptAt, lastSuccessAt, lastDataAt,
                lastObservedAt, lastErrorAt, lastError, consecutiveFailures, nextAttemptAt, lastRecordCount,
                lastLatencyMs);
    }

    private void publishHealth() {
        try {
            publisher.publishHealth(health());
        } catch (Exception e) {
            LOG.warn("Santé de {} non publiée : {}", sourceId(), e.toString());
        }
    }
}
