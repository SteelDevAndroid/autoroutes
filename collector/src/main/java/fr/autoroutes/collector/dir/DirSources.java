package fr.autoroutes.collector.dir;

import fr.autoroutes.collector.source.SourceDescriptor;
import fr.autoroutes.collector.source.SourceDescriptor.Network;
import java.net.URI;
import java.time.Duration;

/** Descripteurs des flux DIR ouverts, tels que vérifiés à l'inventaire (docs/sources-trafic.md). */
public final class DirSources {

    public static final String QTV = "dir-qtv";
    public static final String EVENTS = "dir-events";
    static final String PROVIDER = "Bison Futé – DIR";
    static final String LICENCE = "Licence Ouverte 2.0";
    static final String ATTRIBUTION = "Bison Futé – DIR, Licence Ouverte 2.0";

    private DirSources() {
    }

    public static SourceDescriptor qtv(URI baseUrl) {
        return new SourceDescriptor(QTV, PROVIDER, baseUrl.toString(), LICENCE, ATTRIBUTION, "DATEX II 2.x",
                Network.NON_CONCEDED, Duration.ofMinutes(6), null);
    }

    public static SourceDescriptor events(URI baseUrl) {
        return new SourceDescriptor(EVENTS, PROVIDER, baseUrl.toString(), LICENCE, ATTRIBUTION, "DATEX II 2.x",
                Network.NON_CONCEDED, Duration.ofMinutes(1), null);
    }
}
