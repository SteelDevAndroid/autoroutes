package fr.autoroutes.collector.dir;

import static fr.autoroutes.collector.FixtureServer.fixture;
import static org.assertj.core.api.Assertions.assertThat;

import fr.autoroutes.collector.FixtureServer;
import fr.autoroutes.collector.http.ConditionalFetcher;
import fr.autoroutes.collector.source.FetchContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class DirEventsConnectorTest {

    private static final String RRN = "/Evenementiel-DIR/grt/RRN/";
    private final FixtureServer server = new FixtureServer()
            .serve(RRN + "index.txt", "3714680\n", null, null)
            .serve(RRN + "content.xml", fixture("evenementiel-dir/content-extrait.xml"), "\"c1\"",
                    "Fri, 04 Dec 2026 11:24:33 GMT")
            .serve(RRN + "3714680.xml", fixture("evenementiel-dir/situation-3714680.xml"), null, null);

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void auDemarrageLAgregatPuisLesDerniersUnitairesSontLus() throws Exception {
        var result = connector(3).fetch(at("2026-12-04T12:10:00Z"));

        assertThat(result.events()).hasSize(18);
        assertThat(result.events()).extracting(e -> e.id()).contains("dir-events:261204-001158", "dir-events:230814-001797");
        assertThat(result.removedEventIds()).isEmpty();
        assertThat(result.raw()).hasSize(18);
        // 3714678 et 3714679 n'existent pas sur le serveur de test : un numéro absent n'est pas une panne.
        assertThat(server.requests()).contains(RRN + "3714678.xml", RRN + "3714679.xml", RRN + "3714680.xml");
    }

    @Test
    void sansNouveauFichierRienNEstPublie() throws Exception {
        var connector = connector(1);
        connector.fetch(at("2026-12-04T12:10:00Z")).acknowledge().run();

        var again = connector.fetch(at("2026-12-04T12:11:00Z"));

        assertThat(again.unchanged()).isTrue();
    }

    @Test
    void uneSituationAbsenteDuNouvelAgregatEstRetireeSiElleEstAnterieureALui() throws Exception {
        var connector = connector(1);
        connector.fetch(at("2026-12-04T12:10:00Z")).acknowledge().run();
        // Nouvel agrégat sans la plus ancienne situation (version 2025) ni la situation unitaire du jour.
        var content = fixture("evenementiel-dir/content-extrait.xml");
        var withoutOldest = content.replaceFirst("(?s)<ns2:situation id=\"230814-001797\".*?</ns2:situation>\\s*", "");
        server.serve(RRN + "content.xml", withoutOldest, "\"c2\"", "Fri, 04 Dec 2026 12:24:34 GMT");

        var hourLater = connector.fetch(at("2026-12-04T13:10:00Z"));

        // 261204-001158, mise à jour à 12:09:33 UTC, est antérieure à l'agrégat de 12:24:34 et en est absente : retirée.
        assertThat(hourLater.removedEventIds()).containsExactlyInAnyOrder("dir-events:230814-001797",
                "dir-events:261204-001158");
    }

    @Test
    void uneSituationPlusRecenteQueLAgregatNEstPasRetiree() throws Exception {
        var connector = connector(1);
        connector.fetch(at("2026-12-04T12:10:00Z")).acknowledge().run();
        server.serve(RRN + "content.xml", fixture("evenementiel-dir/content-extrait.xml"), "\"c2\"",
                "Fri, 04 Dec 2026 12:05:00 GMT");

        var hourLater = connector.fetch(at("2026-12-04T13:10:00Z"));

        assertThat(hourLater.removedEventIds()).isEmpty();
    }

    private DirEventsConnector connector(int backfill) {
        return new DirEventsConnector(new ConditionalFetcher(Duration.ofSeconds(2), Duration.ofSeconds(5)),
                server.base(RRN), Duration.ofHours(1), 120, backfill);
    }

    private static FetchContext at(String instant) {
        return new FetchContext(Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }
}
