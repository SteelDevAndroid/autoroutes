package fr.autoroutes.collector.google;

import static fr.autoroutes.collector.google.GoogleDirectionsParserTest.arr;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fr.autoroutes.collector.FixtureServer;
import fr.autoroutes.collector.google.GoogleDirectionsParser.UpstreamException;
import fr.autoroutes.collector.source.FetchContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class GoogleDirectionsConnectorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-08T14:00:00Z"), ZoneOffset.UTC);

    private static final List<GoogleCorridor> TWO_CORRIDORS = List.of(
            GoogleCorridor.DEFAULT_CORRIDORS.get(0),
            GoogleCorridor.DEFAULT_CORRIDORS.get(1));

    static String sampleDirectionsResponse() {
        String traffic = arr(5, 0, "[3900,\"now\"]");
        String summary = arr(11, 1, "\"A1\"", 2, "[129000]", 3, "[4200]", 10, traffic);
        String route = arr(8, 0, summary);
        return ")]}'\n[" + arr(2, 1, "[" + route + "]") + "]";
    }

    @Test
    void publieSitesUneSeuleFoisEtMesuresAvecVitesseSansDebit() throws Exception {
        try (var server = new FixtureServer()
                .serve("/maps", "<html>ok</html>", null, null)
                .serve("/maps/preview/directions", sampleDirectionsResponse(), null, null)) {
            var client = new GoogleDirectionsClient(server.base("/maps"), server.base("/maps/preview/directions"),
                    Duration.ofSeconds(5), Duration.ofSeconds(5), 2_000_000, JSON);
            var connector = new GoogleDirectionsConnector(client,
                    GoogleSources.directions(server.base("/maps/preview/directions"), Duration.ofMinutes(5)),
                    TWO_CORRIDORS, Duration.ofMinutes(5), Duration.ZERO, JSON);

            var first = connector.fetch(new FetchContext(FIXED_CLOCK));
            assertThat(first.unchanged()).isFalse();
            assertThat(first.sites()).hasSize(2);
            assertThat(first.measurements()).hasSize(2).allSatisfy(m -> {
                assertThat(m.sourceId()).isEqualTo("google-directions");
                assertThat(m.speedKmh()).isEqualTo(119.1);
                assertThat(m.flowVehPerHour()).isNull();
                assertThat(m.trafficStatus()).isEqualTo("freeFlow");
            });
            assertThat(first.raw()).hasSize(2);
            assertThat(first.rejections()).isEmpty();
            first.acknowledge().run();

            var second = connector.fetch(new FetchContext(FIXED_CLOCK));
            assertThat(second.sites()).isEmpty();
            assertThat(second.measurements()).hasSize(2);
        }
    }

    @Test
    void interromptImmediatementSurHttp429SansSonderLesCorridorsSuivants() {
        try (var server = new FixtureServer()
                .serve("/maps", "<html>ok</html>", null, null)
                .fail("/maps/preview/directions", 429)) {
            var client = new GoogleDirectionsClient(server.base("/maps"), server.base("/maps/preview/directions"),
                    Duration.ofSeconds(5), Duration.ofSeconds(5), 2_000_000, JSON);
            var connector = new GoogleDirectionsConnector(client,
                    GoogleSources.directions(server.base("/maps/preview/directions"), Duration.ofMinutes(5)),
                    TWO_CORRIDORS, Duration.ofMinutes(5), Duration.ZERO, JSON);

            assertThatThrownBy(() -> connector.fetch(new FetchContext(FIXED_CLOCK)))
                    .isInstanceOf(UpstreamException.class)
                    .hasMessageContaining("429");
            // 1 warmup + 1 seul appel directions (pas de 2e corridor après un 429)
            long dirCalls = server.requests().stream().filter("/maps/preview/directions"::equals).count();
            assertThat(dirCalls).isEqualTo(1);
        }
    }
}
