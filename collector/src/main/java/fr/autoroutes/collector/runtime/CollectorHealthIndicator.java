package fr.autoroutes.collector.runtime;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Expose l'état de chaque source sur {@code /actuator/health} sans faire redémarrer le conteneur lorsqu'un fournisseur
 * externe répond en erreur.
 */
@Component("collector")
public class CollectorHealthIndicator implements HealthIndicator {

    private final CollectionScheduler scheduler;

    public CollectorHealthIndicator(CollectionScheduler scheduler) {
        this.scheduler = scheduler;
    }

    @Override
    public Health health() {
        var sources = new LinkedHashMap<String, Map<String, Object>>();
        for (var h : scheduler.statuses()) {
            var detail = new LinkedHashMap<String, Object>();
            detail.put("status", h.status().name());
            if (h.lastSuccessAt() != null) {
                detail.put("lastSuccessAt", h.lastSuccessAt().toString());
            }
            if (h.lastDataAt() != null) {
                detail.put("lastDataAt", h.lastDataAt().toString());
            }
            if (h.lastObservedAt() != null) {
                detail.put("lastObservedAt", h.lastObservedAt().toString());
            }
            detail.put("consecutiveFailures", h.consecutiveFailures());
            if (h.lastError() != null) {
                detail.put("lastError", h.lastError());
            }
            sources.put(h.source().id(), detail);
        }
        return Health.up().withDetail("sources", sources).build();
    }
}
