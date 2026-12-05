package fr.autoroutes.collector.source;

import fr.autoroutes.collector.model.MeasurementSite;
import fr.autoroutes.collector.model.RawRecord;
import fr.autoroutes.collector.model.Rejection;
import fr.autoroutes.collector.model.TrafficEvent;
import fr.autoroutes.collector.model.TrafficMeasurement;
import java.time.Instant;
import java.util.List;

/**
 * Résultat d'un passage. {@code unchanged} : la source n'a rien publié de neuf (304 ou horodatage identique),
 * ce qui est un succès, pas une panne.
 *
 * @param acknowledge appelé par le cadre une fois tout publié dans Kafka : le connecteur n'avance son état (validateurs
 *                    HTTP, dernier fichier lu) qu'à ce moment, pour qu'une panne Kafka fasse relire le même document
 */
public record FetchResult(boolean unchanged, List<RawRecord> raw, List<TrafficMeasurement> measurements,
                          List<TrafficEvent> events, List<String> removedEventIds, List<MeasurementSite> sites,
                          List<Rejection> rejections, Runnable acknowledge) {

    public static FetchResult nothingNew(Runnable acknowledge) {
        return new FetchResult(true, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), acknowledge);
    }

    public int recordCount() {
        return measurements.size() + events.size();
    }

    /** Horodatage d'observation le plus récent parmi les mesures et événements collectés, ou {@code null}. */
    public Instant latestObservedAt() {
        Instant latest = null;
        for (var m : measurements) {
            if (m.observedAt() != null && (latest == null || m.observedAt().isAfter(latest))) {
                latest = m.observedAt();
            }
        }
        for (var e : events) {
            if (e.updatedAt() != null && (latest == null || e.updatedAt().isAfter(latest))) {
                latest = e.updatedAt();
            }
        }
        return latest;
    }
}
