package fr.autoroutes.collector.datex;

import static fr.autoroutes.collector.FixtureServer.fixture;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Extrait réel de QTV-DIR (publication de 13:11:46, heure de Paris) : les valeurs sortent telles que publiées. */
class MeasuredDataParserTest {

    private final QtvDocument document = MeasuredDataParser.parse(fixture("qtv-dir/qtvDir-extrait.xml"));

    @Test
    void laPeriodeVientDeLAbonnementEtDureSixMinutes() {
        assertThat(document.periodStart()).isEqualTo(Instant.parse("2026-12-04T12:00:00Z"));
        assertThat(document.periodEnd()).isEqualTo(Instant.parse("2026-12-04T12:06:00Z"));
    }

    @Test
    void chaqueStationDeLExtraitDonneUneEntreeAvecSonTexteBrut() {
        assertThat(document.entries()).hasSize(12);
        assertThat(document.entries()).allSatisfy(e -> {
            assertThat(e.failure()).isNull();
            assertThat(e.xml()).startsWith("<siteMeasurements>").endsWith("</siteMeasurements>").contains(e.recordId());
        });
    }

    @Test
    void uneStationSeLitChampParChamp() {
        var m = document.entries().getFirst().measurement();
        assertThat(m.siteId()).isEqualTo("MUM76.h1");
        assertThat(m.observedAt()).isEqualTo(Instant.parse("2026-12-04T12:06:00Z"));
        assertThat(m.flow()).isEqualTo(new QtvDocument.Value(150, 15));
        assertThat(m.speed()).isEqualTo(new QtvDocument.Value(109.0, 15));
        assertThat(m.trafficStatus()).isNull();
    }

    @Test
    void lesZerosSansDonneeElementaireSortentTelsQuels() {
        var m = measurement("MM713.O1");
        assertThat(m.flow()).isEqualTo(new QtvDocument.Value(0, 0));
        assertThat(m.speed()).isEqualTo(new QtvDocument.Value(0.0, 0));
    }

    @Test
    void unEnregistrementMalformeEstSignaleSansPerdreLesAutres() {
        var broken = fixture("qtv-dir/qtvDir-extrait.xml").replaceFirst("<speed>109.0</speed>", "<speed>109.0</vitesse>");
        var parsed = MeasuredDataParser.parse(broken);
        assertThat(parsed.entries()).hasSize(12);
        assertThat(parsed.entries().getFirst().failure()).startsWith("MALFORMED_RECORD");
        assertThat(parsed.entries().getFirst().recordId()).isEqualTo("MUM76.h1");
        assertThat(parsed.entries().stream().skip(1)).allSatisfy(e -> assertThat(e.measurement()).isNotNull());
    }

    @Test
    void traficolorDonneUnStatutEtSonHorodatageSentinelleTelQuel() {
        var lyon = MeasuredDataParser.parse(fixture("traficolor-dir/TraficLyon-extrait.xml"));
        assertThat(lyon.entries()).isNotEmpty();
        assertThat(lyon.entries()).extracting(e -> e.measurement().trafficStatus())
                .contains("freeFlow", "unknown", "heavy", "congested");
        assertThat(lyon.entries()).extracting(e -> e.measurement().observedAt())
                .contains(Instant.parse("1970-01-01T00:00:00Z"));
    }

    @Test
    void unSecondBasicDataVideNEcrasePasUneValeurDejaExtraite() {
        var xml = """
                <d2LogicalModel>
                  <siteMeasurements>
                    <measurementSiteReference id="S1"/>
                    <measurementTimeDefault>2026-12-04T13:06:00+01:00</measurementTimeDefault>
                    <basicData xsi:type="TrafficSpeed"><averageVehicleSpeed numberOfInputValuesUsed="10"><speed>112.0</speed></averageVehicleSpeed></basicData>
                    <basicData xsi:type="TrafficSpeed"/>
                  </siteMeasurements>
                </d2LogicalModel>
                """;
        var parsed = MeasuredDataParser.parse(xml);
        assertThat(parsed.entries()).singleElement()
                .satisfies(e -> assertThat(e.measurement().speed()).isEqualTo(new QtvDocument.Value(112.0, 10)));
    }

    private QtvDocument.SiteMeasurement measurement(String siteId) {
        return document.entries().stream().filter(e -> siteId.equals(e.recordId())).findFirst().orElseThrow().measurement();
    }
}
