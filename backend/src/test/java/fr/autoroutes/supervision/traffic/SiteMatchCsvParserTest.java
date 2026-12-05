package fr.autoroutes.supervision.traffic;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class SiteMatchCsvParserTest {

    @Test
    void parsesRepositorySiteMatchesIncludingQuotedIdentifiers() throws Exception {
        var csv = Path.of("../referentiel/trafic/rattachements-dir.csv");
        var matches = SiteMatchCsvParser.parse(Files.readAllLines(csv, StandardCharsets.UTF_8), "dir-qtv");

        assertThat(matches).hasSizeGreaterThan(1_000);
        assertThat(matches.getFirst().siteId()).isEqualTo("\"#MZo57.2\"");
        assertThat(matches.getFirst().network()).isEqualTo("NON_CONCEDED");
        assertThat(matches.getFirst().graphVersion()).isEqualTo("graph-20261103.json");
        assertThat(matches.getFirst().refVersion()).isEqualTo("Fri, 04 Dec 2026 13:47:37 GMT");
        assertThat(matches.stream().filter(m -> m.segmentId() != null).count()).isEqualTo(588);
    }

    @Test
    void rejectsLinesWithoutExpectedHeader() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        SiteMatchCsvParser.parse(List.of("wrong;header"), "dir-qtv"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
