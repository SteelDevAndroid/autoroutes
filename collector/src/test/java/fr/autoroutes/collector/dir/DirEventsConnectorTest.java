package fr.autoroutes.collector.dir;

import static fr.autoroutes.collector.FixtureServer.fixture;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fr.autoroutes.collector.FixtureServer;
import fr.autoroutes.collector.http.ConditionalFetcher;
import fr.autoroutes.collector.source.FetchContext;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class DirEventsConnectorTest {

    private static final String RRN = "/Evenementiel-DIR/grt/RRN/";
    private static final String UNIT_ENDED = fixture("evenementiel-dir/situation-3714680.xml");
    private static final String UNIT_ACTIVE = UNIT_ENDED.replace("<end>true</end>", "<end>false</end>");

    private final FixtureServer server = new FixtureServer()
            .serve(RRN + "index.txt", "3714680\n", null, null)
            .serve(RRN + "content.xml", fixture("evenementiel-dir/content-extrait.xml"), "\"c1\"",
                    "Fri, 04 Dec 2026 11:24:33 GMT")
            .serve(RRN + "3714680.xml", UNIT_ACTIVE, null, null);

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

    @Test
    void unEvenementClosDansUnUnitaireEmetUnTombstoneSansPublicationActive() throws Exception {
        var connector = connector(1);
        connector.fetch(at("2026-12-04T12:10:00Z")).acknowledge().run();

        server.serve(RRN + "index.txt", "3714681\n", null, null);
        server.serve(RRN + "3714681.xml", UNIT_ENDED, null, null);

        var next = connector.fetch(at("2026-12-04T12:11:00Z"));
        assertThat(next.events()).isEmpty();
        assertThat(next.removedEventIds()).containsExactly("dir-events:261204-001158");
        assertThat(next.raw()).hasSize(1);
    }

    @Test
    void leBackfillNeRessuscitePasUneSituationAnterieureAContentXml() throws Exception {
        // content.xml est plus récent (12:24:34 GMT) que l'unitaire (12:09:33Z) et n'inclut pas 261204-001158 : close.
        server.serve(RRN + "content.xml", fixture("evenementiel-dir/content-extrait.xml"), "\"c2\"",
                "Fri, 04 Dec 2026 12:24:34 GMT");

        var result = connector(1).fetch(at("2026-12-04T12:30:00Z"));
        assertThat(result.events()).extracting(e -> e.id()).doesNotContain("dir-events:261204-001158");
    }

    @Test
    void auRedemarrageLesSituationsDisparuesDeContentXmlSontPurgees() throws Exception {
        var connector = connector(1, () -> Map.of("dir-events:zombie-999", Instant.parse("2026-12-04T10:00:00Z")));

        var result = connector.fetch(at("2026-12-04T12:10:00Z"));

        assertThat(result.removedEventIds()).containsExactly("dir-events:zombie-999");
    }

    @Test
    void unAgregatEn304NAvancePasLIntervalleDeSnapshot() throws Exception {
        var connector = connector(1);
        connector.fetch(at("2026-12-04T12:10:00Z")).acknowledge().run();
        server.requests().clear();

        // À T+1h, content.xml a toujours le même ETag "c1" -> 304.
        connector.fetch(at("2026-12-04T13:10:00Z")).acknowledge().run();
        assertThat(server.requests()).contains(RRN + "content.xml");
        server.requests().clear();

        // Au passage suivant (1 min plus tard), content.xml doit toujours être redemandé car il n'avait pas changé.
        connector.fetch(at("2026-12-04T13:11:00Z"));
        assertThat(server.requests()).contains(RRN + "content.xml");
    }

    @Test
    void unContentXmlHtmlEn200EstRejete() {
        server.serve(RRN + "content.xml", "<html>Maintenance</html>", "\"html\"", "Fri, 04 Dec 2026 12:00:00 GMT");

        assertThatThrownBy(() -> connector(1).fetch(at("2026-12-04T12:10:00Z")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("SituationPublication");
    }

    @Test
    void uneRegressionDIndexReprendViaLAgregatEtLeBackfill() throws Exception {
        var connector = connector(1);
        connector.fetch(at("2026-12-04T12:10:00Z")).acknowledge().run();
        server.requests().clear();

        // L'index régresse (ex. réinitialisation côté DIR) et content.xml change.
        server.serve(RRN + "index.txt", "1\n", null, null);
        server.serve(RRN + "1.xml", UNIT_ACTIVE, null, null);
        server.serve(RRN + "content.xml", fixture("evenementiel-dir/content-extrait.xml"), "\"c3\"",
                "Fri, 04 Dec 2026 12:05:00 GMT");

        var result = connector.fetch(at("2026-12-04T12:11:00Z"));

        assertThat(server.requests()).contains(RRN + "content.xml", RRN + "1.xml");
        assertThat(result.events()).extracting(e -> e.id()).contains("dir-events:261204-001158");
    }

    @Test
    void unDescripteurDirifPrefixeEvenementsEtTombstonesAvecSonIdentifiant() throws Exception {
        var dirifConnector = new DirEventsConnector(
                new ConditionalFetcher(Duration.ofSeconds(2), Duration.ofSeconds(5)),
                DirSources.eventsDirif(server.base(RRN)), server.base(RRN), Duration.ofHours(1), 120, 1, Map::of);

        var initial = dirifConnector.fetch(at("2026-12-04T12:10:00Z"));
        initial.acknowledge().run();
        assertThat(initial.events()).extracting(e -> e.id()).contains("dir-events-dirif:261204-001158")
                .allSatisfy(id -> assertThat(id).startsWith("dir-events-dirif:"));

        server.serve(RRN + "index.txt", "3714681\n", null, null);
        server.serve(RRN + "3714681.xml", UNIT_ENDED, null, null);
        var closed = dirifConnector.fetch(at("2026-12-04T12:11:00Z"));
        assertThat(closed.removedEventIds()).containsExactly("dir-events-dirif:261204-001158");
    }

    private DirEventsConnector connector(int backfill) {
        return connector(backfill, Map::of);
    }

    private DirEventsConnector connector(int backfill, Supplier<Map<String, Instant>> initialKnownLoader) {
        return new DirEventsConnector(new ConditionalFetcher(Duration.ofSeconds(2), Duration.ofSeconds(5)),
                server.base(RRN), Duration.ofHours(1), 120, backfill, initialKnownLoader);
    }

    private static FetchContext at(String instant) {
        return new FetchContext(Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }
}
