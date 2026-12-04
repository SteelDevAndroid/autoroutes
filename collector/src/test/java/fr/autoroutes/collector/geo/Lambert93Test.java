package fr.autoroutes.collector.geo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

/** Valeurs de référence calculées avec PROJ (pyproj, EPSG:2154 → EPSG:4326). */
class Lambert93Test {

    @Test
    void lOrigineDeLaProjectionTombeSurLeMeridienCentral() {
        var p = Lambert93.toWgs84(700_000, 6_600_000);
        assertThat(p.latitude()).isCloseTo(46.5, within(1e-7));
        assertThat(p.longitude()).isCloseTo(3.0, within(1e-7));
    }

    @Test
    void lesStationsDuReferentielDirConcordentAvecProj() {
        var a7 = Lambert93.toWgs84(886_681.44, 6_258_795.0);
        assertThat(a7.latitude()).isCloseTo(43.403764014728125, within(1e-7));
        assertThat(a7.longitude()).isCloseTo(5.30374643272002, within(1e-7));
        var ouest = Lambert93.toWgs84(403_174.47, 6_245_771.5);
        assertThat(ouest.latitude()).isCloseTo(43.24931384646175, within(1e-7));
        assertThat(ouest.longitude()).isCloseTo(-0.6539667346203346, within(1e-7));
    }
}
