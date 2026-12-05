package fr.autoroutes.collector;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Essai manuel de la chaîne complète, flux réels → collecteur → Kafka embarqué, exclu de la CI :
 * {@code mvn test -Dgroups=reseau -DexcludedGroups= -Dtest=EssaiChaineReelleTest}.
 */
@Tag("reseau")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"collector.tick=1s", "collector.sources.dir-events.startup-backfill=10"})
@EmbeddedKafka(partitions = 1)
class EssaiChaineReelleTest {

    @Autowired
    EmbeddedKafkaBroker broker;

    @DynamicPropertySource
    static void kafka(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", () -> System.getProperty("spring.embedded.kafka.brokers"));
    }

    @Test
    void lesDeuxSourcesDirArriventDansKafka() {
        var topics = List.of("tra.traffic-raw", "tra.traffic-measurements", "tra.traffic-sites", "tra.traffic-events",
                "tra.traffic-source-health", "tra.traffic-measurements.dlq", "tra.traffic-events.dlq");
        var counts = new TreeMap<String, Integer>();
        var health = new HashMap<String, String>();
        Map<String, Object> config = new HashMap<>();
        config.put("bootstrap.servers", broker.getBrokersAsString());
        config.put("group.id", "essai");
        config.put("auto.offset.reset", "earliest");
        // Topics créés par le premier envoi : rafraîchir les métadonnées vite pour les voir arriver.
        config.put("metadata.max.age.ms", "1000");
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(java.util.regex.Pattern.compile("tra\\..*"));
            var deadline = System.nanoTime() + Duration.ofSeconds(90).toNanos();
            while (System.nanoTime() < deadline && (health.size() < 2 || counts.getOrDefault("tra.traffic-measurements", 0) == 0
                    || counts.getOrDefault("tra.traffic-events", 0) == 0)) {
                for (var r : consumer.poll(Duration.ofMillis(500))) {
                    counts.merge(r.topic(), 1, Integer::sum);
                    if (r.topic().equals("tra.traffic-source-health")) {
                        health.put(r.key(), r.value().replaceAll(".*\"status\":\"(\\w+)\".*", "$1"));
                    }
                }
            }
            // Laisse arriver la fin des rafales en cours.
            var tail = System.nanoTime() + Duration.ofSeconds(5).toNanos();
            while (System.nanoTime() < tail) {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> counts.merge(r.topic(), 1, Integer::sum));
            }
        }
        topics.forEach(t -> counts.putIfAbsent(t, 0));
        System.out.printf("[CHAINE] messages par topic %s%n", counts);
        System.out.printf("[CHAINE] sante %s%n", health);
        assertThat(health).containsEntry("dir-qtv", "ACTIVE").containsEntry("dir-events", "ACTIVE");
    }
}
