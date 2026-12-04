package fr.autoroutes.collector.model;

/**
 * Un enregistrement DATEX II tel que publié (une station ou une situation), pour le rejeu. Jamais le document entier :
 * le QTV complet dépasse la limite Kafka de 1 Mo.
 *
 * @param documentUrl          document d'origine
 * @param documentLastModified {@code Last-Modified} du document, ou {@code null}
 */
public record RawRecord(int schemaVersion, String sourceId, String recordId, String documentUrl,
                        String documentLastModified, String xml) {
}
