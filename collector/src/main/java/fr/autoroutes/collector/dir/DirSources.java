package fr.autoroutes.collector.dir;

import fr.autoroutes.collector.source.SourceDescriptor;
import fr.autoroutes.collector.source.SourceDescriptor.Network;
import java.net.URI;
import java.time.Duration;

/** Descripteurs des flux DIR ouverts, tels que vérifiés à l'inventaire (docs/sources-trafic.md). */
public final class DirSources {

    public static final String QTV = "dir-qtv";
    public static final String EVENTS = "dir-events";
    public static final String EVENTS_DIRIF = "dir-events-dirif";
    public static final String TRAFICOLOR = "dir-traficolor";
    static final String PROVIDER = "Bison Futé – DIR";
    static final String PROVIDER_DIRIF = "Bison Futé – DIRIF";
    static final String PROVIDER_TRAFICOLOR = "Bison Futé – DIR (Traficolor)";
    static final String LICENCE = "Licence Ouverte 2.0";
    static final String ATTRIBUTION = "Bison Futé – DIR, Licence Ouverte 2.0";
    static final String ATTRIBUTION_DIRIF = "Bison Futé – DIRIF, Licence Ouverte 2.0";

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

    public static SourceDescriptor eventsDirif(URI baseUrl) {
        return new SourceDescriptor(EVENTS_DIRIF, PROVIDER_DIRIF, baseUrl.toString(), LICENCE, ATTRIBUTION_DIRIF,
                "DATEX II 2.x", Network.NON_CONCEDED, Duration.ofMinutes(1), null);
    }

    public static SourceDescriptor traficolor(URI baseUrl, Duration period) {
        return new SourceDescriptor(TRAFICOLOR, PROVIDER_TRAFICOLOR, baseUrl.toString(), LICENCE, ATTRIBUTION,
                "DATEX II 2.x", Network.NON_CONCEDED, period, null);
    }
}
