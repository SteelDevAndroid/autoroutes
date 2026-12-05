package fr.autoroutes.supervision.diffusion;

import static org.assertj.core.api.Assertions.assertThat;

import fr.autoroutes.supervision.SupervisionProperties;
import fr.autoroutes.supervision.aggregation.Delta;
import fr.autoroutes.supervision.aggregation.Snapshot;
import fr.autoroutes.supervision.aggregation.StreamEpoch;
import fr.autoroutes.supervision.referentiel.StationCatalog;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class StreamBroadcasterResumeTest {

    @Test
    void resumeExceedingClientQueueCapacityFallsBackToSnapshot() {
        var clock = Clock.fixed(Instant.parse("2026-12-04T12:00:00Z"), ZoneOffset.UTC);
        var streamCfg = new SupervisionProperties.Stream(10, 2, 50, Duration.ofMinutes(5));
        var props = new SupervisionProperties(ZoneOffset.UTC, null, null, null, streamCfg, null, null, null, null);
        var catalog = new StationCatalog("v1", List.of());
        var broadcaster = new StreamBroadcaster(JsonMapper.builder().build(), clock, new StreamEpoch("e1"), catalog,
                props, new SimpleMeterRegistry());

        var base = Instant.parse("2026-12-04T12:00:00Z");
        broadcaster.publishSnapshot(new Snapshot("e1", 0L, base, List.of()));
        for (long seq = 1; seq <= 4; seq++) {
            broadcaster.publishDelta(new Delta("e1", seq, base.plusSeconds(seq), List.of()),
                    new Snapshot("e1", seq, base.plusSeconds(seq), List.of()));
        }

        var smallResume = broadcaster.initialFrames("e1:3");
        assertThat(smallResume).extracting(StreamFrame::event).containsExactly("delta");

        var largeResume = broadcaster.initialFrames("e1:0");
        assertThat(largeResume).extracting(StreamFrame::event).containsExactly("snapshot");
    }
}
