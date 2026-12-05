package fr.autoroutes.simulator;

import java.time.Clock;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Émission au débit configuré, par lots toutes les 100 ms (la partie fractionnaire est reportée au lot suivant). */
@Component
class SimulatorRunner {

    private static final Logger LOG = LoggerFactory.getLogger(SimulatorRunner.class);
    private static final double BATCHES_PER_SECOND = 10;

    private final EventFactory factory;
    private final KafkaTemplate<String, String> kafka;
    private final SimulatorProperties properties;
    private final Clock clock;
    private final AtomicLong sent = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private double carry;
    private long lastReport;

    SimulatorRunner(EventFactory factory, KafkaTemplate<String, String> kafka, SimulatorProperties properties,
                    StationPool pool, Clock clock) {
        this.factory = factory;
        this.kafka = kafka;
        this.properties = properties;
        this.clock = clock;
        LOG.info("Simulation de {} gares à {} évt/s vers « {} » (DONNÉES SIMULÉES)", pool.size(), properties.rate(), properties.topic());
    }

    @Scheduled(fixedDelay = 100)
    void emit() {
        carry += properties.rate() / BATCHES_PER_SECOND;
        var count = (int) carry;
        carry -= count;
        for (var i = 0; i < count; i++) {
            var record = factory.next();
            var message = new org.apache.kafka.clients.producer.ProducerRecord<>(properties.topic(), record.key(), record.payload());
            if (!properties.provenance().isBlank()) {
                message.headers().add("x-provenance", properties.provenance().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            try {
                kafka.send(message).whenComplete((res, err) -> {
                    if (err != null) {
                        failed.incrementAndGet();
                    } else {
                        sent.incrementAndGet();
                    }
                });
            } catch (org.apache.kafka.common.KafkaException e) {
                failed.incrementAndGet();
                break;
            }
        }
        var now = clock.millis();
        if (now - lastReport >= 60_000) {
            var failures = failed.getAndSet(0);
            if (failures > 0) {
                LOG.warn("{} événements simulés non transmis à Kafka sur la dernière minute ({} émis au total)",
                        failures, sent.get());
            } else {
                LOG.info("{} événements simulés émis, {} gares avec incidents simulés", sent.get(),
                        factory.stationsWithIncidents());
            }
            lastReport = now;
        }
    }
}
