package fr.autoroutes.collector.google;

import fr.autoroutes.collector.source.SourceDescriptor;
import fr.autoroutes.collector.source.SourceDescriptor.Network;
import java.net.URI;
import java.time.Duration;

/** Descripteur de la source expérimentale Google Maps (réseau concédé, désactivée par défaut). */
public final class GoogleSources {

    public static final String DIRECTIONS = "google-directions";
    static final String PROVIDER = "Google Maps (expérimental)";
    static final String LICENCE = "Expérimental – sans licence de réutilisation (Google Maps)";
    static final String ATTRIBUTION = "Google Maps (POC expérimental, réseau concédé)";

    private GoogleSources() {
    }

    public static SourceDescriptor directions(URI directionsUrl, Duration checkInterval) {
        return new SourceDescriptor(
                DIRECTIONS,
                PROVIDER,
                directionsUrl.toString(),
                LICENCE,
                ATTRIBUTION,
                "directions-pb-v1",
                Network.CONCEDED,
                checkInterval,
                Duration.ZERO);
    }
}
