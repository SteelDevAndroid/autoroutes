package fr.autoroutes.collector.runtime;

import fr.autoroutes.collector.CollectorProperties;
import fr.autoroutes.collector.model.SourceHealth;
import fr.autoroutes.collector.model.SourceHealth.Status;
import fr.autoroutes.collector.publish.TrafficPublisher;
import fr.autoroutes.collector.source.FetchContext;
import fr.autoroutes.collector.source.TrafficSourceConnector;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Cadre de collecte d'une source : intervalle, nouvelles tentatives à délai croissant, suspension après N échecs, santé.
 * Ces règles sont ici et non dans les connecteurs, pour qu'elles valent pour toute source. Un runner n'est jamais
 * appelé en parallèle avec lui-même.
 */
public class SourceRunner {

    private static final Logger LOG = LoggerFactory.getLogger(SourceRunner.class);

    private final TrafficSourceConnector connector;
    private final TrafficPublisher publisher;
    private final Duration interval;
    private final CollectorProperties.Failure failure;
    private final Clock clock;

    private Instant nextAttemptAt;
    private Instant lastAttemptAt;
    private Instant lastSuccessAt;
    private Instant lastErrorAt;
    private String lastError;
    private int consecutiveFailures;
    private int lastRecordCount;
    private Long lastLatencyMs;
    private Status status = Status.ACTIVE;

    public SourceRunner(TrafficSourceConnector connector, TrafficPublisher publisher, Duration interval,
                        CollectorProperties.Failure failure, Clock clock) {
        this.connector = connector;
        this.publisher = publisher;
        this.interval = interval;
        this.failure = failure;
        this.clock = clock;
        this.nextAttemptAt = clock.instant();
    }

    public String sourceId() {
        return connector.descriptor().id();
    }

    public boolean isDue() {
        return !clock.instant().isBefore(nextAttemptAt);
    }

    /** Un passage complet : collecte, publication, santé. Ne lève jamais : une source en panne n'arrête pas les autres. */
    public synchronized void runOnce() {
        var started = clock.instant();
        lastAttemptAt = started;
        try {
            var result = connector.fetch(new FetchContext(clock));
            if (!result.unchanged()) {
                publisher.publish(connector.descriptor(), result);
                lastRecordCount = result.recordCount();
            }
            result.acknowledge().run();
            lastSuccessAt = clock.instant();
            lastLatencyMs = Duration.between(started, lastSuccessAt).toMillis();
            consecutiveFailures = 0;
            status = Status.ACTIVE;
            nextAttemptAt = started.plus(interval);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            recordFailure(started, e);
        } catch (Exception e) {
            recordFailure(started, e);
        }
        publishHealth();
    }

    private void recordFailure(Instant started, Exception e) {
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

    public synchronized SourceHealth health() {
        return new SourceHealth(1, connector.descriptor(), status, lastAttemptAt, lastSuccessAt, lastErrorAt, lastError,
                consecutiveFailures, nextAttemptAt, lastRecordCount, lastLatencyMs);
    }

    private void publishHealth() {
        try {
            publisher.publishHealth(health());
        } catch (Exception e) {
            LOG.warn("Santé de {} non publiée : {}", sourceId(), e.toString());
        }
    }
}
