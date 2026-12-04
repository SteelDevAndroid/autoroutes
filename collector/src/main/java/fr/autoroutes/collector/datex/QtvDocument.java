package fr.autoroutes.collector.datex;

import java.time.Instant;
import java.util.List;

/**
 * Un document {@code MeasuredDataPublication} découpé. Chaque entrée garde son texte brut et, s'il a pu être lu,
 * son contenu ; sinon le motif de l'échec.
 */
public record QtvDocument(Instant periodStart, Instant periodEnd, List<Entry> entries) {

    public record Entry(String recordId, String xml, SiteMeasurement measurement, String failure) {
    }

    /**
     * Valeurs telles que publiées, sans interprétation : la normalisation décide de ce qui vaut {@code null}.
     *
     * @param observedAt {@code measurementTimeDefault}, ou {@code null} s'il manque ou ne se lit pas
     */
    public record SiteMeasurement(String siteId, Instant observedAt, Value flow, Value speed, String trafficStatus) {
    }

    /** Une valeur et son {@code numberOfInputValuesUsed} ({@code null} si l'attribut manque). */
    public record Value(double value, Integer inputValuesUsed) {
    }
}
