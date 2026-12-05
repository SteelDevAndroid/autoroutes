package fr.autoroutes.collector.model;

import fr.autoroutes.collector.source.SourceDescriptor;
import java.time.Instant;

/**
 * Santé d'une source, calculée par le cadre de collecte et publiée sur un topic compacté. {@code DISABLED} : configurée
 * mais désactivée, aucune requête émise ; {@code STALE} : joignable mais aucune donnée neuve ou observation fraîche
 * au-delà du seuil configuré.
 */
public record SourceHealth(int schemaVersion, SourceDescriptor source, Status status, Instant lastAttemptAt,
                           Instant lastSuccessAt, Instant lastDataAt, Instant lastObservedAt,
                           Instant lastErrorAt, String lastError, int consecutiveFailures,
                           Instant nextAttemptAt, int lastRecordCount, Long lastLatencyMs) {

    public enum Status { ACTIVE, STALE, ERROR, SUSPENDED, DISABLED }
}
