package fr.autoroutes.supervision.traffic;

import fr.autoroutes.supervision.diffusion.StreamBroadcaster;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Regroupe les deltas de mesures trafic par {@code sourceId:siteId} et les diffuse par lots bornés sur le flux SSE,
 * afin d'éviter la saturation de la file client lors des rafales de collecte (P0-B1).
 */
@Component
@ConditionalOnProperty(name = "supervision.traffic.enabled", havingValue = "true", matchIfMissing = true)
class TrafficSseBatcher {

    static final int MAX_BATCH_SIZE = 200;

    private final StreamBroadcaster broadcaster;
    private final ConcurrentHashMap<String, TrafficViews.MeasurementDelta> pending = new ConcurrentHashMap<>();

    TrafficSseBatcher(StreamBroadcaster broadcaster) {
        this.broadcaster = broadcaster;
    }

    void enqueue(TrafficViews.MeasurementDelta delta) {
        var key = delta.sourceId() + ":" + delta.siteId();
        pending.merge(key, delta, (prev, next) -> next.observedAt().isBefore(prev.observedAt()) ? prev : next);
    }

    @Scheduled(fixedDelayString = "${supervision.traffic.sse-flush-delay:500ms}")
    void flush() {
        if (pending.isEmpty()) {
            return;
        }
        var keys = List.copyOf(pending.keySet());
        var chunk = new ArrayList<TrafficViews.MeasurementDelta>(Math.min(keys.size(), MAX_BATCH_SIZE));
        for (var key : keys) {
            var delta = pending.remove(key);
            if (delta != null) {
                chunk.add(delta);
                if (chunk.size() >= MAX_BATCH_SIZE) {
                    broadcaster.publishTraffic("traffic-delta", Map.of("items", List.copyOf(chunk)));
                    chunk.clear();
                }
            }
        }
        if (!chunk.isEmpty()) {
            broadcaster.publishTraffic("traffic-delta", Map.of("items", List.copyOf(chunk)));
        }
    }
}
