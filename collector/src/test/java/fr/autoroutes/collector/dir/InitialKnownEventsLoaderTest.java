package fr.autoroutes.collector.dir;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"collector.sources.dir-qtv.enabled=false", "collector.sources.dir-events.enabled=false"})
@EmbeddedKafka(partitions = 1)
class InitialKnownEventsLoaderTest {

    @Autowired
    KafkaProperties kafkaProperties;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    EmbeddedKafkaBroker broker;

    @Autowired
    JsonMapper json;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", () -> System.getProperty("spring.embedded.kafka.brokers"));
    }

    @Test
    void accepteUnEvenementSansUpdatedAtSansLeverNullPointerException()
            throws ExecutionException, InterruptedException {
        var topic = "tra.traffic-events-null-test";
        broker.addTopics(new NewTopic(topic, 1, (short) 1));
        kafka.send(topic, "dir-events:null-ts", "{\"id\":\"dir-events:null-ts\",\"updatedAt\":null}").get();
        kafka.send(topic, "dir-events:with-ts",
                "{\"id\":\"dir-events:with-ts\",\"updatedAt\":\"2026-12-04T12:00:00Z\"}").get();

        var loader = new InitialKnownEventsLoader(kafkaProperties, topic, "dir-events", json);
        Map<String, Instant> loaded = loader.load();

        assertThat(loaded).containsKey("dir-events:null-ts")
                .containsEntry("dir-events:with-ts", Instant.parse("2026-12-04T12:00:00Z"));
        assertThat(loaded.get("dir-events:null-ts")).isNull();
    }
}
