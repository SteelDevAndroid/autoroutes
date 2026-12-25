package fr.autoroutes.collector;

import static org.assertj.core.api.Assertions.assertThat;

import fr.autoroutes.collector.dir.DirEventsConnector;
import fr.autoroutes.collector.dir.DirQtvConnector;
import fr.autoroutes.collector.http.ConditionalFetcher;
import fr.autoroutes.collector.model.EventType;
import fr.autoroutes.collector.model.TrafficEvent;
import fr.autoroutes.collector.source.FetchContext;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Essai manuel contre les flux réels, exclu de la CI (qui n'appelle jamais un flux externe) :
 * {@code mvn test -Dgroups=reseau -DexcludedGroups= -Dtest=EssaiFluxReelTest}. Le journal est joint à la PR.
 */
@Tag("reseau")
class EssaiFluxReelTest {

    private static final CollectorProperties.Sources DEFAUTS = new CollectorProperties.Sources(
            new CollectorProperties.DirQtv(true,
                    URI.create("https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/QTV-DIR/"),
                    Duration.ofSeconds(60), Duration.ofMinutes(30)),
            new CollectorProperties.DirEvents(true,
                    URI.create("https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/Evenementiel-DIR/grt/RRN/"),
                    Duration.ofSeconds(60), Duration.ofHours(1), 120, 10, Duration.ofHours(2)),
            new CollectorProperties.DirEventsDirif(false,
                    URI.create("https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/Evenementiel-DIR/grt/DIRIF/"),
                    Duration.ofSeconds(60), Duration.ofHours(1), 120, 10, Duration.ofHours(2)),
            new CollectorProperties.DirTraficolor(false,
                    URI.create("https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/TRAFICOLOR-DIR/TraficLyon/"),
                    Duration.ofSeconds(60), Duration.ofSeconds(60), Duration.ofMinutes(30)),
            new CollectorProperties.GoogleDirections(false,
                    URI.create("https://www.google.com/maps?hl=en&gl=us"),
                    URI.create("https://www.google.com/maps/preview/directions?authuser=0&hl=en&gl=us"),
                    Duration.ofMinutes(5), Duration.ofMillis(1500), Duration.ofMinutes(30)));

    private final ConditionalFetcher fetcher = new ConditionalFetcher(Duration.ofSeconds(10), Duration.ofSeconds(60));
    private final FetchContext context = new FetchContext(Clock.systemUTC());

    @Test
    void qtvDir() throws Exception {
        var connector = new DirQtvConnector(fetcher, DEFAUTS.dirQtv().baseUrl());
        var started = System.nanoTime();
        var result = connector.fetch(context);
        var ms = (System.nanoTime() - started) / 1_000_000;
        result.acknowledge().run();
        var observed = result.measurements().stream().collect(Collectors.groupingBy(m -> m.observedAt(), Collectors.counting()));
        System.out.printf("[QTV-DIR] %d ms ; bruts %d ; mesures %d ; sites %d (dont %d geolocalises) ; rejets %d%n", ms,
                result.raw().size(), result.measurements().size(), result.sites().size(),
                result.sites().stream().filter(s -> s.position() != null).count(), result.rejections().size());
        System.out.printf("[QTV-DIR] observedAt %s ; publishedAt %s ; collectedAt %s%n", observed,
                result.measurements().getFirst().publishedAt(), result.measurements().getFirst().collectedAt());
        System.out.printf("[QTV-DIR] vitesse null %d ; debit null %d ; debit 0 conserve %d%n",
                result.measurements().stream().filter(m -> m.speedKmh() == null).count(),
                result.measurements().stream().filter(m -> m.flowVehPerHour() == null).count(),
                result.measurements().stream().filter(m -> Integer.valueOf(0).equals(m.flowVehPerHour())).count());
        System.out.printf("[QTV-DIR] rejets par motif %s%n", result.rejections().stream()
                .collect(Collectors.groupingBy(r -> r.failureReason(), Collectors.counting())));
        var again = connector.fetch(context);
        System.out.printf("[QTV-DIR] second passage immediat : inchange = %s%n", again.unchanged());
        assertThat(result.measurements()).isNotEmpty();
        assertThat(again.unchanged()).isTrue();
    }

    @Test
    void evenementielDir() throws Exception {
        var connector = new DirEventsConnector(fetcher, DEFAUTS.dirEvents().baseUrl(), Duration.ofHours(1), 120, 10);
        var started = System.nanoTime();
        var result = connector.fetch(context);
        var ms = (System.nanoTime() - started) / 1_000_000;
        System.out.printf("[EVT-DIR] %d ms ; bruts %d ; evenements %d ; rejets %d%n", ms, result.raw().size(),
                result.events().size(), result.rejections().size());
        Map<EventType, Long> types = result.events().stream().flatMap(e -> e.records().stream())
                .collect(Collectors.groupingBy(TrafficEvent.Record::type, Collectors.counting()));
        System.out.printf("[EVT-DIR] types %s%n", types);
        System.out.printf("[EVT-DIR] rejets par motif %s%n", result.rejections().stream()
                .collect(Collectors.groupingBy(r -> r.failureReason(), Collectors.counting())));
        assertThat(result.events()).isNotEmpty();
    }
}
