package fr.autoroutes.collector.model;

import java.time.Instant;
import java.util.List;

/**
 * Événement normalisé (une situation DATEX II), version de schéma 1, dernière version connue. Le numéro de route et le
 * PR sont informatifs : le rattachement au réseau passe par la géométrie.
 *
 * @param id clé Kafka et clé d'idempotence avec {@code version} : {@code sourceId:externalId}
 */
public record TrafficEvent(int schemaVersion, String id, String sourceId, String externalId, int version,
                           String severity, Instant updatedAt, List<Record> records, String rawRecordId) {

    public record Record(String externalId, int version, EventType type, String datexType, String status,
                         Instant startedAt, Instant expectedEndAt, String locationType,
                         List<MeasurementSite.Position> points, String roadRef, String prRef, String direction,
                         List<String> descriptions) {
    }
}
