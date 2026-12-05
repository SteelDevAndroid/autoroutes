package fr.autoroutes.supervision.traffic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Bout en bout du module trafic : topics Kafka -> persistance idempotente partitionnée -> API /api/v1/traffic/* -> SSE.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "supervision.traffic.matches-file=",
                "supervision.traffic.min-confidence=0.7",
                "server.shutdown=immediate"
        })
class TrafficIT {

    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.0");

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @LocalServerPort
    int port;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TrafficRepository repository;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    static void createTopics() throws Exception {
        KAFKA.start();
        try (var admin = AdminClient.create(Map.of("bootstrap.servers", KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(
                    new NewTopic("toll-events", 3, (short) 1),
                    new NewTopic("tra.traffic-measurements", 3, (short) 1),
                    new NewTopic("tra.traffic-events", 3, (short) 1),
                    new NewTopic("tra.traffic-sites", 1, (short) 1),
                    new NewTopic("tra.traffic-source-health", 1, (short) 1))).all().get();
        }
    }

    @Test
    void ingestsTrafficDeduplicatesReplaysAppliesFreshnessCoverageEventsAndSse() throws Exception {
        // 1. Attendre l'ouverture du flux SSE et écouter en tâche de fond les deltas trafic.
        await().atMost(Duration.ofSeconds(15)).until(() ->
                http.send(HttpRequest.newBuilder(uri("/api/v1/snapshot")).build(), HttpResponse.BodyHandlers.ofString()).statusCode() == 200);
        var sseResponse = http.send(HttpRequest.newBuilder(uri("/api/v1/stream")).build(), HttpResponse.BodyHandlers.ofInputStream());
        assertThat(sseResponse.statusCode()).isEqualTo(200);
        var reader = new BufferedReader(new InputStreamReader(sseResponse.body(), StandardCharsets.UTF_8));
        var sseEvents = new CopyOnWriteArrayList<String>();
        var sseThread = Thread.ofVirtual().start(() -> {
            try {
                for (var line = reader.readLine(); line != null; line = reader.readLine()) {
                    if (line.startsWith("event:")) {
                        sseEvents.add(line.substring(6));
                    }
                }
            } catch (IOException ignored) {
                // Fermé à la fin du test.
            }
        });

        try {
            // 2. Rattachements connus : un site non concédé affichable, un site concédé non couvert, un site faible confiance.
            repository.upsertSiteMatches(List.of(
                    new TrafficPayloads.SiteMatch("dir-qtv", "SITE-A7", "DIRCE", "A7", "seg-a7-1", null,
                            "NON_CONCEDED", "AXE_GEOMETRIE_SENS", null, 0.95, 4.0, 120.0, "g1", "r1"),
                    new TrafficPayloads.SiteMatch("dir-qtv", "SITE-LOW", "DIRCE", "A7", "seg-low", null,
                            "NON_CONCEDED", "GEOMETRIE_CARDINAL", null, 0.45, 30.0, 10.0, "g1", "r1"),
                    new TrafficPayloads.SiteMatch("sca-qtv", "SITE-SCA", "ASF", "A7", "seg-sca-1", "ASF",
                            "CONCEDED", "AXE_GEOMETRIE_SENS", null, 0.92, 5.0, 50.0, "g1", "r1")));

            // 3. Site Kafka + SourceHealth (y compris source en ERROR n'affectant pas le péage).
            kafka.send("tra.traffic-sites", "dir-qtv:SITE-A7", json.writeValueAsString(Map.of(
                    "schemaVersion", 1,
                    "sourceId", "dir-qtv",
                    "siteId", "SITE-A7",
                    "operator", "DIRCE",
                    "roadRef", "A0007",
                    "direction", "NORD_SUD",
                    "position", Map.of("latitude", 45.4, "longitude", 4.82),
                    "referenceVersion", "r1"))).get();

            var now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
            kafka.send("tra.traffic-source-health", "dir-qtv", healthJson("dir-qtv", "ACTIVE", "NON_CONCEDED", 0, null, now)).get();
            kafka.send("tra.traffic-source-health", "dir-events", healthJson("dir-events", "ERROR", "NON_CONCEDED", 2, "HTTP 500", now)).get();

            // 4. Mesure temps réel rejouée deux fois : zéro doublon en base, null préservé si absent.
            var recentObservedAt = now.minusSeconds(120);
            var m1 = measurementJson("dir-qtv", "SITE-A7", recentObservedAt, 108.0, 1450);
            kafka.send(new ProducerRecord<>("tra.traffic-measurements", 0, "SITE-A7", m1,
                    List.of(new RecordHeader("x-provenance", "observed".getBytes(StandardCharsets.UTF_8))))).get();
            kafka.send("tra.traffic-measurements", "SITE-A7", m1).get();

            // Mesure sans vitesse (null explicite, jamais 0) ni valeur périmée (45 min) sur SITE-LOW.
            var staleObservedAt = now.minus(45, ChronoUnit.MINUTES);
            var mStale = measurementJson("dir-qtv", "SITE-LOW", staleObservedAt, null, 200);
            kafka.send("tra.traffic-measurements", "SITE-LOW", mStale).get();

            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
                var measurements = get("/api/v1/traffic/measurements?includeLowConfidence=true");
                assertThat(measurements.size()).isEqualTo(2);

                var onlyDisplayable = get("/api/v1/traffic/measurements?road=A0007&includeStale=false");
                assertThat(onlyDisplayable.size()).isEqualTo(1);
                var row = onlyDisplayable.get(0);
                assertThat(row.path("siteId").asString()).isEqualTo("SITE-A7");
                assertThat(row.path("freshness").asString()).isEqualTo("REALTIME");
                assertThat(row.path("speedKmh").asDouble()).isEqualTo(108.0);
                assertThat(row.path("flowVehPerHour").asInt()).isEqualTo(1450);

                var allStaleCheck = get("/api/v1/traffic/measurements?includeLowConfidence=true");
                for (var node : allStaleCheck) {
                    if ("SITE-LOW".equals(node.path("siteId").asString())) {
                        assertThat(node.path("freshness").asString()).isEqualTo("STALE");
                        assertThat(node.path("speedKmh").isNull()).isTrue();
                    }
                }
            });

            // Vérifier l'idempotence SQL : 1 seule ligne dans 6min, sample_count=1 dans hour (pas 2).
            Integer rawCount = jdbc.sql("select count(*) from traffic_measurement_6min where measurement_site_id = 'SITE-A7'")
                    .query(Integer.class).single();
            Integer hourSamples = jdbc.sql("select sum(sample_count) from traffic_measurement_hour where measurement_site_id = 'SITE-A7'")
                    .query(Integer.class).single();
            assertThat(rawCount).isEqualTo(1);
            assertThat(hourSamples).isEqualTo(1);

            // 5. Tronçon couvert vs non couvert.
            var coveredSeg = get("/api/v1/traffic/segments/seg-a7-1");
            assertThat(coveredSeg.path("covered").asBoolean()).isTrue();
            assertThat(coveredSeg.path("measurements").size()).isEqualTo(1);
            var uncoveredSeg = get("/api/v1/traffic/segments/seg-sca-1");
            assertThat(uncoveredSeg.path("covered").asBoolean()).isFalse();

            // 6. Couverture séparée concédé / non-concédé (critère 9).
            var coverage = get("/api/v1/traffic/coverage");
            assertThat(coverage.path("nonConceded").path("sitesDisplayable").asInt()).isEqualTo(1);
            assertThat(coverage.path("nonConceded").path("coveredSegments").asInt()).isEqualTo(1);
            assertThat(coverage.path("nonConceded").path("recentSegmentRatio").asDouble()).isEqualTo(1.0);
            assertThat(coverage.path("conceded").path("coveredSegments").asInt()).isEqualTo(0);
            assertThat(coverage.path("conceded").path("recentSegmentRatio").asDouble()).isEqualTo(0.0);

            // 7. Historique PT6M et PT1H + null préservé.
            var from = staleObservedAt.minusSeconds(60);
            var to = recentObservedAt.plusSeconds(60);
            var hist6m = get("/api/v1/traffic/history?segmentId=seg-a7-1&from=" + from + "&to=" + to + "&step=PT6M");
            assertThat(hist6m.path("points").size()).isEqualTo(1);
            assertThat(hist6m.path("points").get(0).path("speedKmh").asDouble()).isEqualTo(108.0);
            var hourFrom = staleObservedAt.truncatedTo(ChronoUnit.HOURS);
            var hourTo = recentObservedAt.truncatedTo(ChronoUnit.HOURS).plus(1, ChronoUnit.HOURS);
            var hist1hNull = get("/api/v1/traffic/history?siteId=SITE-LOW&from=" + hourFrom + "&to=" + hourTo + "&step=PT1H");
            assertThat(hist1hNull.path("points").size()).isEqualTo(1);
            assertThat(hist1hNull.path("points").get(0).path("speedKmh").isNull()).isTrue();
            assertThat(hist1hNull.path("points").get(0).path("flowVehPerHour").asDouble()).isEqualTo(200.0);

            // 8. Sources en ERROR + flux de péage intact (critère 7).
            var sources = get("/api/v1/traffic/sources");
            assertThat(sources.size()).isEqualTo(2);
            assertThat(sources.get(0).path("id").asString()).isEqualTo("dir-events");
            assertThat(sources.get(0).path("status").asString()).isEqualTo("ERROR");

            var tollEvent = json.writeValueAsString(Map.of(
                    "eventId", UUID.randomUUID().toString(),
                    "stationName", "Ablis",
                    "type", "ENTRY",
                    "eventTime", Instant.now().toString()));
            kafka.send("toll-events", "it-toll", tollEvent).get();
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                var snap = get("/api/v1/snapshot");
                long ablisEntries = 0;
                for (var s : snap.path("stations")) {
                    if (s.path("today").path("entries").asLong() > 0) {
                        ablisEntries += s.path("today").path("entries").asLong();
                    }
                }
                assertThat(ablisEntries).isGreaterThan(0);
            });

            // 9. Événements routiers + tombstone.
            var eventJson = json.writeValueAsString(Map.of(
                    "schemaVersion", 1,
                    "id", "dir-events:SIT-1",
                    "sourceId", "dir-events",
                    "externalId", "SIT-1",
                    "version", 2,
                    "severity", "high",
                    "updatedAt", now.toString(),
                    "rawRecordId", "SIT-1#2",
                    "records", List.of(Map.of(
                            "externalId", "REC-1",
                            "version", 2,
                            "type", "ACCIDENT",
                            "datexType", "Accident",
                            "status", "active",
                            "roadRef", "A0007",
                            "points", List.of(Map.of("latitude", 45.4, "longitude", 4.82)),
                            "descriptions", List.of("Accident voie droite")))));
            kafka.send("tra.traffic-events", "dir-events:SIT-1", eventJson).get();
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                var events = get("/api/v1/traffic/events?road=A0007");
                assertThat(events.size()).isEqualTo(1);
                assertThat(events.get(0).path("id").asString()).isEqualTo("dir-events:SIT-1");
            });

            // Tombstone Kafka (valeur nulle).
            kafka.send("tra.traffic-events", "dir-events:SIT-1", null).get();
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                    assertThat(get("/api/v1/traffic/events").size()).isZero());

            // 10. Flux SSE contient traffic-delta, traffic-event et traffic-source.
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                    assertThat(sseEvents).contains("traffic-delta", "traffic-event", "traffic-source"));

            // 11. Traficolor DIR partage le référentiel de stations/rattachements dir-qtv sans fausser la couverture.
            var traficolor = measurementJson("dir-traficolor", "SITE-A7", recentObservedAt, null, null, "heavy", 60);
            kafka.send("tra.traffic-measurements", "SITE-A7", traficolor).get();
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                var bySource = get("/api/v1/traffic/measurements?source=dir-traficolor");
                assertThat(bySource.size()).isEqualTo(1);
                var item = bySource.get(0);
                assertThat(item.path("siteId").asString()).isEqualTo("SITE-A7");
                assertThat(item.path("segmentId").asString()).isEqualTo("seg-a7-1");
                assertThat(item.path("displayable").asBoolean()).isTrue();
                assertThat(item.path("latitude").asDouble()).isEqualTo(45.4);
                assertThat(item.path("longitude").asDouble()).isEqualTo(4.82);
                assertThat(item.path("speedKmh").isNull()).isTrue();
                assertThat(item.path("flowVehPerHour").isNull()).isTrue();
                assertThat(item.path("trafficStatus").asString()).isEqualTo("heavy");
                assertThat(item.path("freshness").asString()).isEqualTo("REALTIME");
            });

            var segWithBoth = get("/api/v1/traffic/segments/seg-a7-1");
            assertThat(segWithBoth.path("covered").asBoolean()).isTrue();
            assertThat(segWithBoth.path("measurements").size()).isEqualTo(2);
            assertThat(segWithBoth.path("measurements").get(0).path("sourceId").asString()).isEqualTo("dir-qtv");
            assertThat(segWithBoth.path("measurements").get(1).path("sourceId").asString()).isEqualTo("dir-traficolor");

            var coverageAfterTraficolor = get("/api/v1/traffic/coverage");
            assertThat(coverageAfterTraficolor.path("nonConceded").path("sitesDisplayable").asInt()).isEqualTo(1);
            assertThat(coverageAfterTraficolor.path("nonConceded").path("coveredSegments").asInt()).isEqualTo(1);
            assertThat(coverageAfterTraficolor.path("nonConceded").path("recentSegmentRatio").asDouble()).isEqualTo(1.0);
            assertThat(coverageAfterTraficolor.path("conceded").path("recentSegmentRatio").asDouble()).isEqualTo(0.0);
        } finally {
            reader.close();
            sseThread.join(1_000);
            http.close();
        }
    }

    private String measurementJson(String sourceId, String siteId, Instant observedAt, Double speed, Integer flow) {
        return measurementJson(sourceId, siteId, observedAt, speed, flow, null, 360);
    }

    private String measurementJson(String sourceId, String siteId, Instant observedAt, Double speed, Integer flow,
                                   String trafficStatus, int periodSeconds) {
        var map = new java.util.LinkedHashMap<String, Object>();
        map.put("schemaVersion", 1);
        map.put("id", sourceId + ":" + siteId + ":" + observedAt);
        map.put("sourceId", sourceId);
        map.put("sourceRecordId", siteId + "-1");
        map.put("measurementSiteId", siteId);
        map.put("observedAt", observedAt.toString());
        map.put("periodSeconds", periodSeconds);
        map.put("publishedAt", observedAt.plusSeconds(30).toString());
        map.put("collectedAt", observedAt.plusSeconds(40).toString());
        map.put("speedKmh", speed);
        map.put("flowVehPerHour", flow);
        map.put("trafficStatus", trafficStatus);
        map.put("rawRecordId", siteId + "@" + observedAt);
        return json.writeValueAsString(map);
    }

    private String healthJson(String sourceId, String status, String network, int failures, String error, Instant now) {
        var source = Map.of(
                "id", sourceId,
                "provider", "Bison Futé – DIR",
                "url", "https://tipi.bison-fute.gouv.fr/example",
                "licence", "Licence Ouverte 2.0",
                "attribution", "DIR",
                "formatVersion", "DATEX II 2.x",
                "network", network,
                "publicationPeriod", "PT6M");
        var map = new java.util.LinkedHashMap<String, Object>();
        map.put("schemaVersion", 1);
        map.put("source", source);
        map.put("status", status);
        map.put("lastAttemptAt", now.toString());
        map.put("lastError", error);
        map.put("consecutiveFailures", failures);
        map.put("lastRecordCount", 0);
        return json.writeValueAsString(map);
    }

    private JsonNode get(String path) throws Exception {
        var response = http.send(HttpRequest.newBuilder(uri(path)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(path).isEqualTo(200);
        return json.readTree(response.body());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}
