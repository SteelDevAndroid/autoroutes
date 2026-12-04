package fr.autoroutes.collector.source;

import java.time.Duration;

/**
 * Identité d'une source, publiée avec sa santé : l'interface affiche la licence et l'attribution sans les connaître.
 *
 * @param network           réseau couvert ; une vitesse d'un réseau ne s'extrapole jamais à l'autre
 * @param retentionAllowed  durée de conservation permise par la licence ; {@code null} = non bornée par la licence
 */
public record SourceDescriptor(String id, String provider, String url, String licence, String attribution,
                               String formatVersion, Network network, Duration publicationPeriod,
                               Duration retentionAllowed) {

    public enum Network { NON_CONCEDED, CONCEDED, MIXED }
}
