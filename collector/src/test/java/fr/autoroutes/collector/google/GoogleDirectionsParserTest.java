package fr.autoroutes.collector.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import fr.autoroutes.collector.google.GoogleDirectionsParser.CalibrationNeededException;
import fr.autoroutes.collector.google.GoogleDirectionsParser.UpstreamException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class GoogleDirectionsParserTest {

    private final GoogleDirectionsParser parser = new GoogleDirectionsParser(JsonMapper.builder().build());

    @Test
    void extraitDureeLiveVitesseStatutEtFourchette() throws Exception {
        String traffic = arr(5, 0, "[4290,\"now\"]", 4, "[4096,5239,\"1 hr 8 min to 1 hr 27 min\"]");
        String summary = arr(11, 1, "\"A6\"", 2, "[100000]", 3, "[3600]", 10, traffic);
        String route = arr(8, 0, summary);
        String payload = ")]}'\n[" + arr(2, 1, "[" + route + "]") + "]";

        var routes = parser.parse(payload);
        assertThat(routes).hasSize(1);
        var r = routes.getFirst();
        assertThat(r.summary()).isEqualTo("A6");
        assertThat(r.live()).isTrue();
        assertThat(r.trafficSeconds()).isEqualTo(4290.0);
        assertThat(r.typicalLowSeconds()).isEqualTo(4096.0);
        assertThat(r.typicalHighSeconds()).isEqualTo(5239.0);
        assertThat(r.factorClamped()).isCloseTo(4290.0 / 3600.0, within(1e-6));
        assertThat(r.speedKmh()).isEqualTo(83.9);
        assertThat(r.trafficStatus()).isEqualTo("heavy");
    }

    @Test
    void trieLesSpansEtEcarteLesEntreesInvalides() throws Exception {
        String spansBlock = arr(6, 5, "[[[2,5000,800],[1,2000,0],[0,1000,300],[1,1500,400]]]");
        String traffic = arr(5, 0, "[700,\"now\"]");
        String summary = arr(11, 2, "[10000]", 3, "[600]", 10, traffic);
        String route = arr(8, 0, summary, 3, spansBlock);
        String payload = "[" + arr(2, 1, "[" + route + "]") + "]";

        var r = parser.parse(payload).getFirst();
        assertThat(r.spans()).hasSize(2);
        assertThat(r.spans().get(0).startMeters()).isEqualTo(1500.0);
        assertThat(r.spans().get(0).grade()).isEqualTo("moderate");
        assertThat(r.spans().get(1).startMeters()).isEqualTo(5000.0);
        assertThat(r.spans().get(1).grade()).isEqualTo("heavy");
        assertThat(r.trafficStatus()).isEqualTo("congested");
    }

    @Test
    void sansBlocTraficRendLiveFalseEtVitesseNull() throws Exception {
        String summary = arr(11, 2, "[10000]", 3, "[600]");
        String route = arr(8, 0, summary);
        var r = parser.parse("[" + arr(2, 1, "[" + route + "]") + "]").getFirst();
        assertThat(r.live()).isFalse();
        assertThat(r.speedKmh()).isNull();
        assertThat(r.factorClamped()).isNull();
        assertThat(r.trafficStatus()).isEqualTo("unknown");
    }

    @Test
    void decodeLaPolyligneDeltaE7() throws Exception {
        String geom = "[[[488189000,11100],[23556000,-22200]]]";
        String summary = arr(11, 2, "[1000]", 3, "[60]");
        String route = arr(4, 0, summary);
        var line = parser.parse("[" + arr(8, 1, "[" + route + "]", 7, geom) + "]").getFirst().polyline();
        assertThat(line).hasSize(2);
        assertThat(line.get(0).lat()).isCloseTo(48.8189, within(1e-6));
        assertThat(line.get(0).lng()).isCloseTo(2.3556, within(1e-6));
        assertThat(line.get(1).lat()).isCloseTo(48.82001, within(1e-6));
        assertThat(line.get(1).lng()).isCloseTo(2.35338, within(1e-6));
    }

    @Test
    void rejetteHtmlAvecStopProbingEtSchemaDeriveEnCalibration() {
        assertThatThrownBy(() -> parser.parse("<!DOCTYPE html><html><body>Consent</body></html>"))
                .isInstanceOf(UpstreamException.class)
                .satisfies(e -> assertThat(((UpstreamException) e).stopProbing()).isTrue());

        assertThatThrownBy(() -> parser.parse("[[null,null]]"))
                .isInstanceOf(CalibrationNeededException.class);
    }

    @Test
    void buildPbRecentreLeViewportEtForceLeModeVoiture() {
        String pb = GoogleDirectionsPb.build(48.42868, 2.53899, 47.32415, 4.48766, 1.0);
        assertThat(pb).doesNotContain("24960.741896132306")
                .doesNotContain("-121.7527808")
                .contains("!1e0")
                .contains("3d48.42868")
                .contains("4d4.48766");
    }

    static String arr(int size, Object... at) {
        var slots = new String[size];
        Arrays.fill(slots, "null");
        for (int i = 0; i < at.length; i += 2) {
            slots[(Integer) at[i]] = (String) at[i + 1];
        }
        return "[" + String.join(",", slots) + "]";
    }
}
