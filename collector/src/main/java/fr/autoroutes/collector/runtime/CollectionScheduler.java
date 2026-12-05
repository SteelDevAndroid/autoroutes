package fr.autoroutes.collector.runtime;

import fr.autoroutes.collector.model.SourceHealth;
import fr.autoroutes.collector.publish.TrafficPublisher;
import fr.autoroutes.collector.source.SourceDescriptor;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Lance chaque source due dans son propre fil virtuel : une source lente ou en panne ne retarde pas les autres. Le
 * collecteur tourne en une seule instance (ADR 0001) ; plusieurs instances publieraient chacune les mêmes messages,
 * sans doublon en base grâce aux identifiants déterministes, mais en double dans Kafka.
 */
public class CollectionScheduler {

    private static final Logger LOG = LoggerFactory.getLogger(CollectionScheduler.class);

    private final List<SourceRunner> runners;
    private final List<SourceDescriptor> disabled;
    private final TrafficPublisher publisher;
    private final Set<String> running = ConcurrentHashMap.newKeySet();

    public CollectionScheduler(List<SourceRunner> runners, List<SourceDescriptor> disabled, TrafficPublisher publisher) {
        this(runners, disabled, publisher, new SimpleMeterRegistry());
    }

    public CollectionScheduler(List<SourceRunner> runners, List<SourceDescriptor> disabled, TrafficPublisher publisher,
                               MeterRegistry meters) {
        this.runners = runners;
        this.disabled = disabled;
        this.publisher = publisher;
        for (var source : disabled) {
            meters.gauge("traffic.collector.source.status", Tags.of("source", source.id()),
                    SourceHealth.Status.DISABLED, SourceRunner::statusCode);
        }
    }

    /** Une source désactivée est annoncée comme telle, sans qu'aucune requête ne parte vers elle. */
    @EventListener(ApplicationReadyEvent.class)
    public void announceDisabled() {
        for (var source : disabled) {
            try {
                publisher.publishHealth(disabledHealth(source));
            } catch (Exception e) {
                LOG.warn("Santé de {} non publiée : {}", source.id(), e.toString());
            }
        }
        LOG.info("Sources actives : {} ; désactivées : {}", runners.stream().map(SourceRunner::sourceId).toList(),
                disabled.stream().map(SourceDescriptor::id).toList());
    }

    public List<SourceHealth> statuses() {
        var result = new ArrayList<SourceHealth>(runners.size() + disabled.size());
        runners.forEach(r -> result.add(r.health()));
        disabled.forEach(d -> result.add(disabledHealth(d)));
        return List.copyOf(result);
    }

    private static SourceHealth disabledHealth(SourceDescriptor source) {
        return new SourceHealth(1, source, SourceHealth.Status.DISABLED, null, null, null, null, null, null, 0, null,
                0, null);
    }

    @Scheduled(fixedDelayString = "${collector.tick:10s}")
    public void tick() {
        for (var runner : runners) {
            if (runner.isDue() && running.add(runner.sourceId())) {
                Thread.ofVirtual().name("collect-" + runner.sourceId()).start(() -> {
                    try {
                        runner.runOnce();
                    } finally {
                        running.remove(runner.sourceId());
                    }
                });
            }
        }
    }
}
