package fr.autoroutes.collector.datex;

import static fr.autoroutes.collector.FixtureServer.fixture;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

/** Référentiel réel : 20 noms de colonnes pour 19 champs, lu par position (inventaire, 1.1). */
class RefDirParserTest {

    private final RefDirParser.Result result = RefDirParser.parse("dir-qtv", fixture("qtv-dir/refDir-extrait.csv"),
            "Fri, 04 Dec 2026 12:05:38 GMT");

    @Test
    void toutesLesLignesDeLExtraitSontLues() {
        assertThat(result.rejections()).isEmpty();
        assertThat(result.sites()).hasSize(10);
    }

    @Test
    void uneStationGeolocaliseeSeLitChampParChamp() {
        var s = site("MM713.O1");
        assertThat(s.operator()).isEqualTo("DIRMED");
        assertThat(s.roadRef()).isEqualTo("A7");
        assertThat(s.prStart()).isEqualTo("13PR267D");
        assertThat(s.prStartOffsetM()).isEqualTo(861);
        assertThat(s.prEnd()).isEqualTo("13PR268D");
        assertThat(s.prEndOffsetM()).isEqualTo(361);
        assertThat(s.direction()).isEqualTo("NORD_SUD");
        assertThat(s.lengthM()).isEqualTo(517);
        assertThat(s.lanes()).isNull();
        assertThat(s.trafficolorCode()).isEqualTo("MA13");
        assertThat(s.referenceVersion()).isEqualTo("Fri, 04 Dec 2026 12:05:38 GMT");
        assertThat(s.position().latitude()).isCloseTo(43.403764014728125, within(1e-7));
        assertThat(s.position().longitude()).isCloseTo(5.30374643272002, within(1e-7));
    }

    @Test
    void uneStationSansCoordonneesNAPasDePositionNiDeRouteDevinee() {
        var s = site("MUM76.h1");
        assertThat(s.position()).isNull();
        assertThat(s.roadRef()).isNull();
        assertThat(s.direction()).isNull();
        assertThat(s.lengthM()).isEqualTo(3035);
    }

    @Test
    void uneLigneDUnAutreNombreDeChampsEstRejeteePlutotQueLueDeTravers() {
        var parsed = RefDirParser.parse("dir-qtv", "X1;DIRA;;N1;;0;;;;;;;0;0;;;;;;\nX2;DIRA;;;;0;;;;;;;0;0;;;;;\n", null);
        assertThat(parsed.sites()).extracting(s -> s.siteId()).containsExactly("X2");
        assertThat(parsed.rejections()).singleElement()
                .satisfies(r -> assertThat(r.failureReason()).isEqualTo("SITE_FIELD_COUNT_20"));
    }

    @Test
    void unBomUtf8EnDebutDeFichierEstIgnore() {
        var csv = "\uFEFFcode_pme;source;source_2;code_insee_commune;axe;pr_deb;abs_deb;pr_fin;abs_fin;sens;longueur;voies;x_deb;y_deb;x_fin;y_fin;col17;col18;code_traficolor;col20\n"
                + "X2;DIRA;;;;0;;;;;;;0;0;;;;;\n";
        var parsed = RefDirParser.parse("dir-qtv", csv, "v1");
        assertThat(parsed.rejections()).isEmpty();
        assertThat(parsed.sites()).extracting(s -> s.siteId()).containsExactly("X2");
    }

    private fr.autoroutes.collector.model.MeasurementSite site(String id) {
        return result.sites().stream().filter(s -> s.siteId().equals(id)).findFirst().orElseThrow();
    }
}
