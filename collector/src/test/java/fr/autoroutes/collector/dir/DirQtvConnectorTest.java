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

class DirQtvConnectorTest {

    private static final String LAST_MODIFIED = "Fri, 04 Dec 2026 12:11:48 GMT";
    private static final FetchContext CONTEXT =
            new FetchContext(Clock.fixed(Instant.parse("2026-12-04T12:12:00Z"), ZoneOffset.UTC));

    private final FixtureServer server = new FixtureServer()
            .serve("/QTV-DIR/date.txt", "2026-12-04T13:11:46+0100", "\"d1\"", LAST_MODIFIED)
            .serve("/QTV-DIR/qtvDir.xml", fixture("qtv-dir/qtvDir-extrait.xml"), "\"q1\"", LAST_MODIFIED)
            .serve("/QTV-DIR/refDir.csv", fixture("qtv-dir/refDir-extrait.csv"), "\"r1\"", "Fri, 04 Dec 2026 12:05:38 GMT");

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void unDocumentNeufDonneBrutsMesuresEtSites() throws Exception {
        var result = connector().fetch(CONTEXT);

        assertThat(result.unchanged()).isFalse();
        assertThat(result.raw()).hasSize(12).allSatisfy(r -> {
            assertThat(r.sourceId()).isEqualTo("dir-qtv");
            assertThat(r.documentLastModified()).isEqualTo(LAST_MODIFIED);
            assertThat(r.xml()).startsWith("<siteMeasurements>");
        });
        assertThat(result.measurements()).hasSize(12).allSatisfy(m -> {
            assertThat(m.observedAt()).isEqualTo(Instant.parse("2026-12-04T12:06:00Z"));
            assertThat(m.publishedAt()).isEqualTo(Instant.parse("2026-12-04T12:11:48Z"));
            assertThat(m.collectedAt()).isEqualTo(Instant.parse("2026-12-04T12:12:00Z"));
            assertThat(m.periodSeconds()).isEqualTo(360);
        });
        // L'extrait a été choisi pour ses cas limites : seules 2 stations sur 12 ont une vitesse non nulle.
        assertThat(result.measurements()).filteredOn(m -> m.speedKmh() == null).hasSize(10);
        assertThat(result.sites()).hasSize(10);
        assertThat(result.rejections()).isEmpty();
    }

    @Test
    void unDateTxtInchangeNeTelechargePasLeDocument() throws Exception {
        var connector = connector();
        connector.fetch(CONTEXT).acknowledge().run();
        server.requests().clear();

        var again = connector.fetch(CONTEXT);

        assertThat(again.unchanged()).isTrue();
        assertThat(server.requests()).containsExactly("/QTV-DIR/date.txt");
    }

    @Test
    void sansAccuseDePublicationLeDocumentEstRelu() throws Exception {
        var connector = connector();
        var first = connector.fetch(CONTEXT);
        // Pas d'acknowledge : la publication Kafka a échoué.
        var second = connector.fetch(CONTEXT);

        assertThat(second.unchanged()).isFalse();
        assertThat(second.measurements()).extracting(m -> m.id())
                .containsExactlyElementsOf(first.measurements().stream().map(m -> m.id()).toList());
    }

    private DirQtvConnector connector() {
        return new DirQtvConnector(new ConditionalFetcher(Duration.ofSeconds(2), Duration.ofSeconds(5)),
                server.base("/QTV-DIR/"));
    }
}
