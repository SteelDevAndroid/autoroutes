package fr.autoroutes.collector;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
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
 * Chaîne complète pour la source expérimentale {@code google-directions} (activée explicitement dans le test,
 * rejouée contre {@link FixtureServer} sans aucun appel Internet) jusqu'aux topics Kafka {@code tra.*}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"collector.tick=200ms",
                "collector.sources.dir-qtv.enabled=false",
                "collector.sources.dir-events.enabled=false",
                "collector.sources.dir-events-dirif.enabled=false",
                "collector.sources.dir-traficolor.enabled=false",
                "collector.sources.google-directions.enabled=true",
                "collector.sources.google-directions.request-delay=0ms"})
@Import(GoogleDirectionsIntegrationTest.FixedClockConfig.class)
@EmbeddedKafka(partitions = 1)
class GoogleDirectionsIntegrationTest {

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2026-12-08T14:00:00Z"), ZoneOffset.UTC);
        }
    }

    private static final FixtureServer SERVER = new FixtureServer()
            .serve("/maps", "<html>ok</html>", null, null)
            .serve("/maps/preview/directions", directionsFixture(), null, null);

    @Autowired
    EmbeddedKafkaBroker broker;

    @Autowired
    JsonMapper json;

    @DynamicPropertySource
    static void sources(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", () -> System.getProperty("spring.embedded.kafka.brokers"));
        registry.add("collector.sources.google-directions.warm-url", () -> SERVER.base("/maps").toString());
        registry.add("collector.sources.google-directions.directions-url",
                () -> SERVER.base("/maps/preview/directions").toString());
    }

    @AfterAll
    static void stop() {
        SERVER.close();
    }

    @Test
    void publieSitesMesuresEtSanteSurKafka() {
        var sites = poll("tra.traffic-sites", 7);
        assertThat(sites).hasSize(7).allSatisfy(r -> {
            assertThat(header(r, "x-source")).isEqualTo("google-directions");
            assertThat(r.key()).startsWith("google-directions:");
        });

        var measurements = poll("tra.traffic-measurements", 7);
        assertThat(measurements).hasSize(7).allSatisfy(r -> {
            assertThat(header(r, "x-source")).isEqualTo("google-directions");
            var node = json.readTree(r.value());
            assertThat(node.get("speedKmh").asDouble()).isEqualTo(115.2);
            assertThat(node.get("flowVehPerHour").isNull()).isTrue();
            assertThat(node.get("trafficStatus").asString()).isEqualTo("freeFlow");
        });

        var health = new HashMap<String, String>();
        var googleHealth = new String[1];
        for (var r : poll("tra.traffic-source-health", 5)) {
            var node = json.readTree(r.value());
            health.put(r.key(), node.get("status").asString());
            if ("google-directions".equals(r.key())) {
                googleHealth[0] = r.value();
            }
        }
        assertThat(health).containsEntry("google-directions", "ACTIVE")
                .containsEntry("dir-qtv", "DISABLED")
                .containsEntry("dir-events", "DISABLED")
                .containsEntry("dir-events-dirif", "DISABLED")
                .containsEntry("dir-traficolor", "DISABLED");
        assertThat(googleHealth[0]).contains("\"network\":\"CONCEDED\"");
    }

    private static String directionsFixture() {
        String traffic = arr(5, 0, "[3125,\"now\"]");
        String summary = arr(11, 1, "\"A6\"", 2, "[100000]", 3, "[3200]", 10, traffic);
        String route = arr(8, 0, summary);
        return ")]}'\n[" + arr(2, 1, "[" + route + "]") + "]";
    }

    private static String arr(int size, Object... at) {
        var slots = new String[size];
        Arrays.fill(slots, "null");
        for (int i = 0; i < at.length; i += 2) {
            slots[(Integer) at[i]] = (String) at[i + 1];
        }
        return "[" + String.join(",", slots) + "]";
    }

    private List<ConsumerRecord<String, String>> poll(String topic, int atLeast) {
        Map<String, Object> config = new HashMap<>();
        config.put("bootstrap.servers", broker.getBrokersAsString());
        config.put("group.id", "test-google-" + topic);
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
