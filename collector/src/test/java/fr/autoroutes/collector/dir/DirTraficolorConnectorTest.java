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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class DirTraficolorConnectorTest {

    private static final String BASE = "/TRAFICOLOR-DIR/TraficLyon/";
    private static final String OLDER_FILE = "TraficLyon_DataTRT_20261204_130837.xml";
    private static final String LATEST_FILE = "TraficLyon_DataTRT_20261204_130937.xml";
    private static final String LAST_MODIFIED = "Fri, 04 Dec 2026 12:09:38 GMT";
    private static final FetchContext CONTEXT =
            new FetchContext(Clock.fixed(Instant.parse("2026-12-04T12:10:00Z"), ZoneOffset.UTC));

    private static final String INDEX_HTML = """
            <html><body><pre>
            <a href="../secret_DataTRT_20991231_235959.xml">..</a>
            <a href="sub/file_DataTRT_20991231_235959.xml">sub</a>
            <a href="%s">%s</a>
            <a href="%s">%s</a>
            </pre></body></html>
            """.formatted(OLDER_FILE, OLDER_FILE, LATEST_FILE, LATEST_FILE);

    private final FixtureServer server = new FixtureServer()
            .serve(BASE, INDEX_HTML, "\"idx1\"", LAST_MODIFIED)
            .serve(BASE + LATEST_FILE, fixture("traficolor-dir/TraficLyon-extrait.xml"), "\"t1\"", LAST_MODIFIED);

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void extraitLeDernierFichierEtNormaliseLesStatutsEnRejetantLesSentinelles() throws Exception {
        var result = connector().fetch(CONTEXT);

        assertThat(result.unchanged()).isFalse();
        assertThat(server.requests()).containsExactly(BASE, BASE + LATEST_FILE);
        assertThat(result.raw()).hasSize(10).allSatisfy(r -> {
            assertThat(r.sourceId()).isEqualTo("dir-traficolor");
            assertThat(r.recordId()).contains("@").doesNotEndWith("@?");
            assertThat(r.xml()).startsWith("<siteMeasurements>");
        });
        assertThat(result.measurements()).hasSize(8).allSatisfy(m -> {
            assertThat(m.sourceId()).isEqualTo("dir-traficolor");
            assertThat(m.periodSeconds()).isEqualTo(60);
            assertThat(m.speedKmh()).isNull();
            assertThat(m.flowVehPerHour()).isNull();
            assertThat(m.trafficStatus()).isIn("freeFlow", "unknown", "heavy", "congested");
            assertThat(m.publishedAt()).isEqualTo(Instant.parse("2026-12-04T12:09:38Z"));
            assertThat(m.collectedAt()).isEqualTo(Instant.parse("2026-12-04T12:10:00Z"));
        });
        assertThat(result.rejections()).hasSize(2).allSatisfy(r -> {
            assertThat(r.sourceId()).isEqualTo("dir-traficolor");
            assertThat(r.failureReason()).isEqualTo("IMPLAUSIBLE_OBSERVED_AT");
        });
        assertThat(result.sites()).isEmpty();
    }

    @Test
    void indexInchangeEn304OuMemeNomDeFichierNeRetelechargePasLeXml() throws Exception {
        var connector = connector();
        connector.fetch(CONTEXT).acknowledge().run();
        server.requests().clear();

        // Index en 304 (même ETag "idx1").
        var notModified = connector.fetch(CONTEXT);
        assertThat(notModified.unchanged()).isTrue();
        assertThat(server.requests()).containsExactly(BASE);

        server.requests().clear();
        // L'index répond 200 avec un nouvel ETag mais toujours le même dernier fichier.
        server.serve(BASE, INDEX_HTML + "<!-- touch -->", "\"idx2\"", LAST_MODIFIED);
        var sameLatest = connector.fetch(CONTEXT);
        assertThat(sameLatest.unchanged()).isTrue();
        assertThat(server.requests()).containsExactly(BASE);
    }

    @Test
    void sansAccuseDePublicationLeFichierEstRelu() throws Exception {
        var connector = connector();
        var first = connector.fetch(CONTEXT);
        // Pas d'acknowledge() : la publication Kafka a échoué.
        server.serve(BASE, INDEX_HTML, "\"idx2\"", LAST_MODIFIED);
        var second = connector.fetch(CONTEXT);

        assertThat(second.unchanged()).isFalse();
        assertThat(second.measurements()).extracting(m -> m.id())
                .containsExactlyElementsOf(first.measurements().stream().map(m -> m.id()).toList());
    }

    @Test
    void indexVideReponseHtmlOuDocumentVideEstRejete() {
        var connector = connector();

        server.serve(BASE, "<html><body>Aucun fichier</body></html>", "\"emptyIdx\"", LAST_MODIFIED);
        assertThatThrownBy(() -> connector.fetch(CONTEXT))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("_DataTRT_");

        server.serve(BASE, INDEX_HTML, "\"idxHtml\"", LAST_MODIFIED);
        server.serve(BASE + LATEST_FILE, "<html><body>Maintenance</body></html>", "\"html\"", LAST_MODIFIED);
        assertThatThrownBy(() -> connector.fetch(CONTEXT))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("MeasuredDataPublication");

        server.serve(BASE + LATEST_FILE,
                "<d2LogicalModel><payloadPublication xsi:type=\"MeasuredDataPublication\"/></d2LogicalModel>",
                "\"emptyDoc\"", LAST_MODIFIED);
        assertThatThrownBy(() -> connector.fetch(CONTEXT))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("vide");
    }

    private DirTraficolorConnector connector() {
        return new DirTraficolorConnector(new ConditionalFetcher(Duration.ofSeconds(2), Duration.ofSeconds(5)),
                server.base(BASE), Duration.ofSeconds(60));
    }
}
