package fr.autoroutes.collector.model;

import java.time.Instant;

/**
 * Mesure normalisée, version de schéma 1 (ADR 0001, section 6). L'unité est dans le nom du champ ; une valeur absente
 * vaut {@code null}, jamais zéro. Ni taux d'occupation, ni voie, ni sens : aucun flux ouvert ne les fournit, et le sens
 * appartient au site. La fraîcheur n'est pas stockée : elle se calcule à la lecture depuis {@code observedAt}.
 *
 * @param id               déterministe : {@code sourceId:measurementSiteId:observedAt}, pour qu'un rejeu ne crée aucun doublon
 * @param observedAt       fin de la période de mesure
 * @param publishedAt      date de publication du document par la source ({@code Last-Modified} HTTP)
 * @param rawRecordId      enregistrement brut d'origine dans {@code traffic-raw}, pour le rejeu
 */
public record TrafficMeasurement(int schemaVersion, String id, String sourceId, String sourceRecordId,
                                 String measurementSiteId, Instant observedAt, int periodSeconds, Instant publishedAt,
                                 Instant collectedAt, Double speedKmh, Integer flowVehPerHour, String trafficStatus,
                                 String rawRecordId) {

    public static final int SCHEMA_VERSION = 1;

    public static String idOf(String sourceId, String siteId, Instant observedAt) {
        return sourceId + ":" + siteId + ":" + observedAt;
    }
}
