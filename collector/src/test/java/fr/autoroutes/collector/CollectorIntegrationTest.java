package fr.autoroutes.collector;

import static fr.autoroutes.collector.FixtureServer.fixture;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

/**
 * De la source HTTP (rejouée en local) jusqu'à Kafka. QTV-DIR répond, l'Événementiel répond 500 : la seconde passe en
 * erreur, la première continue (critère 7, côté collecteur).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"collector.tick=200ms", "collector.failure.initial-backoff=1h"})
@Import(CollectorIntegrationTest.FixedClockConfig.class)
@EmbeddedKafka(partitions = 1)
class CollectorIntegrationTest {

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2026-12-04T12:12:00Z"), ZoneOffset.UTC);
        }
    }

    private static final FixtureServer SERVER = new FixtureServer()
            .serve("/QTV-DIR/date.txt", "2026-12-04T13:11:46+0100", "\"d1\"", "Fri, 04 Dec 2026 12:11:48 GMT")
            .serve("/QTV-DIR/qtvDir.xml", fixture("qtv-dir/qtvDir-extrait.xml"), "\"q1\"", "Fri, 04 Dec 2026 12:11:48 GMT")
            .serve("/QTV-DIR/refDir.csv", fixture("qtv-dir/refDir-extrait.csv"), "\"r1\"", "Fri, 04 Dec 2026 12:05:38 GMT")
            .fail("/RRN/index.txt", 500);

    @Autowired
    EmbeddedKafkaBroker broker;

    @Autowired
    JsonMapper json;

    @Autowired
    KafkaProperties kafkaProperties;

    @LocalServerPort
    int port;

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
    void lesMesuresArriventDansKafkaEtLaSourceEnPanneEstSignalee() throws Exception {
        assertThat(kafkaProperties.getProducer().getProperties().get("compression.type"))
                .as("compression pure JVM requise pour /tmp noexec dans les conteneurs durcis")
                .isEqualTo("gzip");
        var measurements = poll("tra.traffic-measurements", 12);
        assertThat(measurements).hasSize(12);
        var first = measurements.stream().filter(r -> r.key().equals("MUM76.h1")).findFirst().orElseThrow();
        assertThat(header(first, "x-provenance")).isEqualTo("observed");
        assertThat(header(first, "x-source")).isEqualTo("dir-qtv");
        var value = json.readTree(first.value());
        assertThat(value.get("schemaVersion").asInt()).isEqualTo(1);
        assertThat(value.get("id").asString()).isEqualTo("dir-qtv:MUM76.h1:2026-12-04T12:06:00Z");
        assertThat(value.get("speedKmh").asDouble()).isEqualTo(109.0);
        assertThat(value.get("flowVehPerHour").asInt()).isEqualTo(150);
        var zero = measurements.stream().filter(r -> r.key().equals("MM713.O1")).findFirst().orElseThrow();
        assertThat(json.readTree(zero.value()).get("speedKmh").isNull()).as("absence publiée null, jamais 0").isTrue();

        assertThat(poll("tra.traffic-raw", 12)).hasSize(12).allSatisfy(r -> assertThat(r.key()).isEqualTo("dir-qtv"));
        assertThat(poll("tra.traffic-sites", 10)).hasSize(10);

        var health = new HashMap<String, String>();
        for (var r : poll("tra.traffic-source-health", 5)) {
            health.put(r.key(), json.readTree(r.value()).get("status").asString());
        }
        assertThat(health).containsEntry("dir-qtv", "ACTIVE")
                .containsEntry("dir-events", "ERROR")
                .containsEntry("dir-events-dirif", "DISABLED")
                .containsEntry("dir-traficolor", "DISABLED")
                .containsEntry("google-directions", "DISABLED");

        var http = HttpClient.newHttpClient();
        var readiness = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/actuator/health/readiness"))
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(readiness.statusCode()).isEqualTo(200);
        assertThat(readiness.body()).contains("\"UP\"");

        var prometheus = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/actuator/prometheus"))
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(prometheus.statusCode()).isEqualTo(200);
        assertThat(prometheus.body()).contains("traffic_collector_source_status");
    }

    private List<ConsumerRecord<String, String>> poll(String topic, int atLeast) {
        Map<String, Object> config = new HashMap<>();
        config.put("bootstrap.servers", broker.getBrokersAsString());
        config.put("group.id", "test-" + topic);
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
