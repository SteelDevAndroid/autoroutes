package fr.autoroutes.collector.datex;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RecordSplitterTest {

    @Test
    void ignoreUneBaliseAutoFermanteEtAccepteUnPrefixeAvecTiret() {
        var xml = """
                <d2LogicalModel>
                  <siteMeasurements id="vide"/>
                  <ns-2:siteMeasurements><measurementSiteReference id="S1"/></ns-2:siteMeasurements>
                </d2LogicalModel>
                """;

        var fragments = RecordSplitter.split(xml, "siteMeasurements");
        assertThat(fragments).singleElement()
                .satisfies(f -> assertThat(f).contains("id=\"S1\"").doesNotContain("id=\"vide\""));
        assertThat(RecordSplitter.header(xml, "siteMeasurements")).contains("<d2LogicalModel>");
    }
}
