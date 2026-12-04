package fr.autoroutes.collector.model;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Motif de rejet publié dans un topic {@code .dlq}. Ne contient jamais l'enregistrement brut, comme
 * {@code toll-events.rejected} : il se retrouve par {@code recordId} dans {@code traffic-raw}.
 *
 * @param kind          {@code measurement} ou {@code event}, pour choisir le topic de rejet
 * @param failureReason nommé {@code failure_reason} comme dans les rejets de péage, champ que lit le diagnostic de file morte
 */
public record Rejection(int schemaVersion, String sourceId, String kind, String recordId,
                        @JsonProperty("failure_reason") String failureReason,
                        String field) {

    public static Rejection measurement(String sourceId, String recordId, String reason, String field) {
        return new Rejection(1, sourceId, "measurement", recordId, reason, field);
    }

    public static Rejection event(String sourceId, String recordId, String reason, String field) {
        return new Rejection(1, sourceId, "event", recordId, reason, field);
    }
}
