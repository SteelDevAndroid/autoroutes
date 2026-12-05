package fr.autoroutes.supervision.traffic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import fr.autoroutes.supervision.diffusion.StreamBroadcaster;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class TrafficSseBatcherTest {

    @Test
    @SuppressWarnings("unchecked")
    void coalesceDeltasBySiteAndChunksIntoBatches() {
        var broadcaster = mock(StreamBroadcaster.class);
        var batcher = new TrafficSseBatcher(broadcaster);

        var t1 = Instant.parse("2026-12-04T12:00:00Z");
        var t2 = Instant.parse("2026-12-04T12:06:00Z");
        batcher.enqueue(new TrafficViews.MeasurementDelta("id1", "dir-qtv", "S1", t1, 360, 80.0, 100, null, "OBSERVED"));
        batcher.enqueue(new TrafficViews.MeasurementDelta("id2", "dir-qtv", "S1", t2, 360, 95.0, 120, null, "OBSERVED"));
        batcher.enqueue(new TrafficViews.MeasurementDelta("id0", "dir-qtv", "S1", t1, 360, 50.0, 90, null, "OBSERVED"));

        batcher.flush();

        var captor = ArgumentCaptor.forClass(Object.class);
        verify(broadcaster, times(1)).publishTraffic(eq("traffic-delta"), captor.capture());
        var payload = (Map<String, List<TrafficViews.MeasurementDelta>>) captor.getValue();
        assertThat(payload.get("items")).hasSize(1);
        assertThat(payload.get("items").getFirst().id()).isEqualTo("id2");
        assertThat(payload.get("items").getFirst().speedKmh()).isEqualTo(95.0);
    }
}
