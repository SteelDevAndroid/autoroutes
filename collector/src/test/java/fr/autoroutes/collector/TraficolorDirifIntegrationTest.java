package fr.autoroutes.collector;

import static fr.autoroutes.collector.FixtureServer.fixture;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Chaîne complète pour les deux sources DIR optionnelles ({@code dir-events-dirif} et {@code dir-traficolor}) :
 * relecture de fixtures locales jusqu'aux topics Kafka, y compris le rejet DLQ des horodatages sentinelles 1970.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"collector.tick=200ms",
                "collector.sources.dir-qtv.enabled=false",
                "collector.sources.dir-events.enabled=false",
                "collector.sources.dir-events-dirif.enabled=true",
                "collector.sources.dir-events-dirif.startup-backfill=1",
                "collector.sources.dir-traficolor.enabled=true"})
@Import(TraficolorDirifIntegrationTest.FixedClockConfig.class)
@EmbeddedKafka(partitions = 1)
class TraficolorDirifIntegrationTest {

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2026-12-04T12:10:00Z"), ZoneOffset.UTC);
        }
    }

    private static final String UNIT_ACTIVE = fixture("evenementiel-dir/situation-3714680.xml")
            .replace("<end>true</end>", "<end>false</end>");

    private static final FixtureServer SERVER = new FixtureServer()
            .serve("/DIRIF/index.txt", "3714680\n", null, null)
            .serve("/DIRIF/content.xml", fixture("evenementiel-dir/content-extrait.xml"), "\"c1\"",
                    "Fri, 04 Dec 2026 11:24:33 GMT")
            .serve("/DIRIF/3714680.xml", UNIT_ACTIVE, null, null)
            .serve("/TRAFICOLOR/",
                    "<a href=\"TraficLyon_DataTRT_20261204_130937.xml\">TraficLyon_DataTRT_20261204_130937.xml</a>",
                    "\"idx1\"", "Fri, 04 Dec 2026 12:09:38 GMT")
            .serve("/TRAFICOLOR/TraficLyon_DataTRT_20261204_130937.xml",
                    fixture("traficolor-dir/TraficLyon-extrait.xml"), "\"t1\"", "Fri, 04 Dec 2026 12:09:38 GMT");

    @Autowired
    EmbeddedKafkaBroker broker;

    @Autowired
    JsonMapper json;

    @DynamicPropertySource
    static void sources(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", () -> System.getProperty("spring.embedded.kafka.brokers"));
        registry.add("collector.sources.dir-qtv.base-url", () -> SERVER.base("/QTV-DIR/").toString());
        registry.add("collector.sources.dir-events.base-url", () -> SERVER.base("/RRN/").toString());
        registry.add("collector.sources.dir-events-dirif.base-url", () -> SERVER.base("/DIRIF/").toString());
        registry.add("collector.sources.dir-traficolor.base-url", () -> SERVER.base("/TRAFICOLOR/").toString());
    }

    @AfterAll
    static void stop() {
        SERVER.close();
    }

    @Test
    void dirifEtTraficolorPublientVersKafkaEtDlq() {
        var measurements = poll("tra.traffic-measurements", 8);
        assertThat(measurements).hasSize(8).allSatisfy(r -> {
            assertThat(header(r, "x-source")).isEqualTo("dir-traficolor");
            var node = json.readTree(r.value());
            assertThat(node.get("trafficStatus").isNull()).isFalse();
        });

        var dlq = poll("tra.traffic-measurements.dlq", 2);
        assertThat(dlq).hasSize(2).allSatisfy(r -> {
            assertThat(header(r, "x-source")).isEqualTo("dir-traficolor");
            assertThat(r.key()).endsWith("@1970-01-01T00:00:00Z");
            assertThat(r.value()).contains("IMPLAUSIBLE_OBSERVED_AT");
        });

        var events = poll("tra.traffic-events", 18);
        assertThat(events).hasSize(18).allSatisfy(r -> {
            assertThat(header(r, "x-source")).isEqualTo("dir-events-dirif");
            assertThat(r.key()).startsWith("dir-events-dirif:");
        });

        var health = new HashMap<String, String>();
        for (var r : poll("tra.traffic-source-health", 5)) {
            health.put(r.key(), json.readTree(r.value()).get("status").asString());
        }
        assertThat(health).containsEntry("dir-qtv", "DISABLED")
                .containsEntry("dir-events", "DISABLED")
                .containsEntry("dir-events-dirif", "ACTIVE")
                .containsEntry("dir-traficolor", "ACTIVE")
                .containsEntry("google-directions", "DISABLED");
    }

    private List<ConsumerRecord<String, String>> poll(String topic, int atLeast) {
        Map<String, Object> config = new HashMap<>();
        config.put("bootstrap.servers", broker.getBrokersAsString());
        config.put("group.id", "test-opt-" + topic);
        config.put("auto.offset.reset", "earliest");
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(topic));
            var records = new ArrayList<ConsumerRecord<String, String>>();
            var deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (records.size() < atLeast && System.nanoTime() < deadline) {
                consumer.poll(Duration.ofMillis(200)).forEach(records::add);
            }
            return records;
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }
}
