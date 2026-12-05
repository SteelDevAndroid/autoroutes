package fr.autoroutes.collector.datex;

import static fr.autoroutes.collector.FixtureServer.fixture;
import static org.assertj.core.api.Assertions.assertThat;

import fr.autoroutes.collector.model.EventType;
import fr.autoroutes.collector.model.MeasurementSite.Position;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Fichier unitaire et extrait de l'agrégat Événementiel DIR réels. */
class SituationParserTest {

    @Test
    void unFichierUnitaireSeLitChampParChamp() {
        var entries = SituationParser.parse(fixture("evenementiel-dir/situation-3714680.xml"));
        assertThat(entries).singleElement().satisfies(e -> assertThat(e.failure()).isNull());
        var s = entries.getFirst().situation();
        assertThat(s.id()).isEqualTo("261204-001158");
        assertThat(s.version()).isEqualTo(2);
        assertThat(s.severity()).isEqualTo("low");
        assertThat(s.versionTime()).isEqualTo(Instant.parse("2026-12-04T12:09:33.695Z"));
        var r = s.records().getFirst();
        assertThat(r.id()).isEqualTo("261204-001158-1");
        assertThat(r.version()).isEqualTo(2);
        assertThat(r.datexType()).isEqualTo("VehicleObstruction");
        assertThat(r.validityStatus()).isEqualTo("definedByValidityTimeSpec");
        assertThat(r.startTime()).isEqualTo(Instant.parse("2026-12-04T11:25:14.121Z"));
        assertThat(r.endTime()).isEqualTo(Instant.parse("2026-12-04T11:25:14.121Z"));
        assertThat(r.locationType()).isEqualTo("Point");
        assertThat(r.points()).containsExactly(new Position(49.34251, -1.0428741));
        assertThat(r.roadNumber()).isEqualTo("N0013");
        assertThat(r.direction()).isEqualTo("eastBound");
        assertThat(r.comments()).contains("De Cherbourg vers Paris", "situé 2728 m à l'ouest de La Cambe - Vouilly");
        assertThat(r.ended()).isTrue();
        assertThat(r.cancelled()).isFalse();
        assertThat(s.isClosed()).isTrue();
    }

    @Test
    void unEvenementAnnuleEstReconnuClos() {
        var cancelled = fixture("evenementiel-dir/situation-3714680.xml")
                .replace("<end>true</end>", "<cancel>true</cancel>");
        var entries = SituationParser.parse(cancelled);
        assertThat(entries).singleElement().satisfies(e -> {
            assertThat(e.situation().records().getFirst().ended()).isFalse();
            assertThat(e.situation().records().getFirst().cancelled()).isTrue();
            assertThat(e.situation().isClosed()).isTrue();
        });
    }

    @Test
    void lAgregatAvecPrefixeNs2DonneDixSeptSituationsDeTypesConnus() {
        var entries = SituationParser.parse(fixture("evenementiel-dir/content-extrait.xml"));
        assertThat(entries).hasSize(17).allSatisfy(e -> assertThat(e.failure()).isNull());
        assertThat(entries.stream().flatMap(e -> e.situation().records().stream()))
                .extracting(r -> EventType.of(r.datexType())).doesNotContain(EventType.OTHER).hasSizeGreaterThan(17);
        assertThat(entries.stream().flatMap(e -> e.situation().records().stream()))
                .extracting(SituationParser.SituationRecord::locationType).containsOnly("Point", "Linear");
    }

    @Test
    void uneSituationMalformeeEstSignaleeSansPerdreLesAutres() {
        var broken = fixture("evenementiel-dir/content-extrait.xml").replaceFirst("<ns2:overallSeverity>", "<ns2:gravite>");
        var entries = SituationParser.parse(broken);
        assertThat(entries).hasSize(17);
        assertThat(entries.getFirst().failure()).startsWith("MALFORMED_RECORD");
        assertThat(entries.getFirst().recordId()).isEqualTo("230814-001797");
        assertThat(entries.stream().skip(1)).allSatisfy(e -> assertThat(e.situation()).isNotNull());
    }
}
