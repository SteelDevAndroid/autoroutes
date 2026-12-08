package fr.autoroutes.collector;

import static org.assertj.core.api.Assertions.assertThat;

import fr.autoroutes.collector.runtime.CollectionScheduler;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Avec {@code enabled: false}, aucune requête ne part vers la source, qui est annoncée désactivée (critère 10). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"collector.tick=100ms", "collector.sources.dir-qtv.enabled=false",
                "collector.sources.dir-events.enabled=false",
                "collector.sources.dir-events-dirif.enabled=false",
                "collector.sources.dir-traficolor.enabled=false",
                "collector.sources.google-directions.enabled=false"})
@EmbeddedKafka(partitions = 1)
class DisabledSourcesTest {

    private static final FixtureServer SERVER = new FixtureServer();

    @Autowired
    EmbeddedKafkaBroker broker;

    @Autowired
    CollectionScheduler scheduler;

    @DynamicPropertySource
    static void sources(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", () -> System.getProperty("spring.embedded.kafka.brokers"));
        registry.add("collector.sources.dir-qtv.base-url", () -> SERVER.base("/QTV-DIR/").toString());
        registry.add("collector.sources.dir-events.base-url", () -> SERVER.base("/RRN/").toString());
        registry.add("collector.sources.dir-events-dirif.base-url", () -> SERVER.base("/DIRIF/").toString());
        registry.add("collector.sources.dir-traficolor.base-url", () -> SERVER.base("/TRAFICOLOR/").toString());
        registry.add("collector.sources.google-directions.warm-url", () -> SERVER.base("/maps").toString());
        registry.add("collector.sources.google-directions.directions-url", () -> SERVER.base("/maps/preview/directions").toString());
    }

    @AfterAll
    static void stop() {
        SERVER.close();
    }

    @Test
    void aucuneRequeteEtUneSanteDesactivee() throws Exception {
        scheduler.tick();
        Thread.sleep(500);
        assertThat(SERVER.requests()).isEmpty();

        var config = new HashMap<String, Object>();
        config.put("bootstrap.servers", broker.getBrokersAsString());
        config.put("group.id", "test-disabled");
        config.put("auto.offset.reset", "earliest");
        var statuses = new HashMap<String, String>();
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of("tra.traffic-source-health"));
            var deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (statuses.size() < 5 && System.nanoTime() < deadline) {
                consumer.poll(Duration.ofMillis(200)).forEach(r -> statuses.put(r.key(), r.value()));
            }
        }
        assertThat(statuses).containsOnlyKeys("dir-qtv", "dir-events", "dir-events-dirif", "dir-traficolor",
                "google-directions");
        assertThat(statuses.values()).allSatisfy(v -> assertThat(v).contains("\"status\":\"DISABLED\""));
        assertThat(statuses).extractingByKeys("dir-qtv", "dir-events", "dir-events-dirif", "dir-traficolor")
                .allSatisfy(v -> assertThat(v).contains("\"licence\":\"Licence Ouverte 2.0\""));
        assertThat(SERVER.requests()).isEmpty();
    }
}
