package fr.autoroutes.collector.dir;

import static org.assertj.core.api.Assertions.assertThat;

import fr.autoroutes.collector.datex.QtvDocument.SiteMeasurement;
import fr.autoroutes.collector.datex.QtvDocument.Value;
import fr.autoroutes.collector.model.TrafficMeasurement;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Une mesure absente reste null, jamais zéro (règle 3) ; une mesure normale passe champ par champ. */
class QtvNormalizerTest {

    private static final Instant OBSERVED = Instant.parse("2026-12-04T12:06:00Z");
    private static final Instant PUBLISHED = Instant.parse("2026-12-04T12:11:48Z");
    private static final Instant COLLECTED = Instant.parse("2026-12-04T12:12:00Z");

    @Test
    void uneMesureCompletePasseChampParChamp() {
        var m = accept(new SiteMeasurement("MUM76.h1", OBSERVED, new Value(150, 15), new Value(109.0, 15), null));
        assertThat(m).isEqualTo(new TrafficMeasurement(1, "dir-qtv:MUM76.h1:2026-12-04T12:06:00Z", "dir-qtv",
                "MUM76.h1@2026-12-04T12:06:00Z", "MUM76.h1", OBSERVED, 360, PUBLISHED, COLLECTED, 109.0, 150, null,
                "MUM76.h1@2026-12-04T12:06:00Z"));
    }

    @Test
    void sansDonneeElementaireLaValeurPublieeDevientNull() {
        var m = accept(new SiteMeasurement("MM713.O1", OBSERVED, new Value(0, 0), new Value(0.0, 0), null));
        assertThat(m.flowVehPerHour()).isNull();
        assertThat(m.speedKmh()).isNull();
    }

    @Test
    void uneValeurNonNulleSansDonneeElementaireDevientNullAussi() {
        var m = accept(new SiteMeasurement("X", OBSERVED, new Value(2750, 0), new Value(68.0, 0), null));
        assertThat(m.flowVehPerHour()).isNull();
        assertThat(m.speedKmh()).isNull();
    }

    @Test
    void unDebitNulMesureEstConserveMaisPasUneVitesseNulle() {
        var m = accept(new SiteMeasurement("MSR69.V1", OBSERVED, new Value(0, 360), new Value(0.0, 360), null));
        assertThat(m.flowVehPerHour()).isZero();
        assertThat(m.speedKmh()).isNull();
    }

    @Test
    void uneVitesseNulleAvecDesVehiculesComptesDevientNull() {
        var m = accept(new SiteMeasurement("MB333.e6", OBSERVED, new Value(1140, 114), new Value(0.0, 114), null));
        assertThat(m.flowVehPerHour()).isEqualTo(1140);
        assertThat(m.speedKmh()).isNull();
    }

    @Test
    void uneValeurAbsenteDuDocumentResteNull() {
        var m = accept(new SiteMeasurement("X", OBSERVED, null, null, null));
        assertThat(m.flowVehPerHour()).isNull();
        assertThat(m.speedKmh()).isNull();
    }

    @Test
    void unHorodatageSentinelleOuAbsentEstRejeteAvecSonMotif() {
        var sentinel = QtvNormalizer.normalize("dir-qtv", new SiteMeasurement("X", Instant.EPOCH, null, null, "unknown"),
                360, PUBLISHED, COLLECTED, "X@raw");
        assertThat(sentinel).isInstanceOfSatisfying(QtvNormalizer.Rejected.class, r -> {
            assertThat(r.rejection().failureReason()).isEqualTo("IMPLAUSIBLE_OBSERVED_AT");
            assertThat(r.rejection().recordId()).isEqualTo("X@raw");
        });
        var missing = QtvNormalizer.normalize("dir-qtv", new SiteMeasurement("X", null, null, null, null),
                360, PUBLISHED, COLLECTED, "X@raw");
        assertThat(missing).isInstanceOfSatisfying(QtvNormalizer.Rejected.class,
                r -> assertThat(r.rejection().failureReason()).isEqualTo("MISSING_OBSERVED_AT"));
    }

    @Test
    void lIdentifiantEstLeMemeAChaqueRejeu() {
        var measurement = new SiteMeasurement("MUM76.h1", OBSERVED, new Value(150, 15), new Value(109.0, 15), null);
        assertThat(accept(measurement).id()).isEqualTo(accept(measurement).id());
    }

    @Test
    void lesValeursNonFiniesOuHorsBornesDeviennentNull() {
        var nan = accept(new SiteMeasurement("X", OBSERVED, new Value(Double.NaN, 5), new Value(Double.NaN, 5), null));
        assertThat(nan.flowVehPerHour()).isNull();
        assertThat(nan.speedKmh()).isNull();

        var inf = accept(new SiteMeasurement("X", OBSERVED, new Value(Double.POSITIVE_INFINITY, 5),
                new Value(Double.NEGATIVE_INFINITY, 5), null));
        assertThat(inf.flowVehPerHour()).isNull();
        assertThat(inf.speedKmh()).isNull();

        var extreme = accept(new SiteMeasurement("X", OBSERVED, new Value(100_000, 5), new Value(350.0, 5), null));
        assertThat(extreme.flowVehPerHour()).isNull();
        assertThat(extreme.speedKmh()).isNull();
    }

    private static TrafficMeasurement accept(SiteMeasurement m) {
        var outcome = QtvNormalizer.normalize("dir-qtv", m, 360, PUBLISHED, COLLECTED,
                DirQtvConnector.rawRecordId(m.siteId(), OBSERVED));
        assertThat(outcome).isInstanceOf(QtvNormalizer.Accepted.class);
        return ((QtvNormalizer.Accepted) outcome).measurement();
    }
}
