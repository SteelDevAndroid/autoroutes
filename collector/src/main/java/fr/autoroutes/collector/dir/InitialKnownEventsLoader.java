package fr.autoroutes.collector.dir;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import tools.jackson.databind.json.JsonMapper;

/**
 * Recharge au démarrage l'état courant des situations actives d'une source depuis le topic compacté
 * {@code traffic-events}, afin de retirer par tombstone toute situation disparue de {@code content.xml} pendant un arrêt.
 */
public class InitialKnownEventsLoader {

    private static final Logger LOG = LoggerFactory.getLogger(InitialKnownEventsLoader.class);
    private static final Duration METADATA_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration POLL_LIMIT = Duration.ofSeconds(30);

    private final KafkaProperties kafkaProperties;
    private final String eventsTopic;
    private final String sourcePrefix;
    private final JsonMapper json;

    public InitialKnownEventsLoader(KafkaProperties kafkaProperties, String eventsTopic, String sourceId, JsonMapper json) {
        this.kafkaProperties = kafkaProperties;
        this.eventsTopic = eventsTopic;
        this.sourcePrefix = sourceId + ":";
        this.json = json;
    }

    public Map<String, Instant> load() {
        var props = new HashMap<>(kafkaProperties.buildConsumerProperties());
        kafkaProperties.getProducer().getProperties().forEach((k, v) -> {
            if (k.startsWith("sasl.") && v != null && !v.isBlank()) {
                props.putIfAbsent(k, v);
            }
        });
        props.remove(ConsumerConfig.GROUP_ID_CONFIG);
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        try (var consumer = new KafkaConsumer<String, String>(props)) {
            var topics = consumer.listTopics(METADATA_TIMEOUT);
            var infos = topics.get(eventsTopic);
            if (infos == null || infos.isEmpty()) {
                return Map.of();
            }
            var partitions = infos.stream().map(i -> new TopicPartition(eventsTopic, i.partition())).toList();
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            var endOffsets = consumer.endOffsets(partitions, METADATA_TIMEOUT);
            if (endOffsets.values().stream().allMatch(offset -> offset <= 0)) {
                return Map.of();
            }

            var known = new HashMap<String, Instant>();
            var deadline = System.nanoTime() + POLL_LIMIT.toNanos();
            while (System.nanoTime() < deadline) {
                for (var record : consumer.poll(Duration.ofMillis(200))) {
                    var key = record.key();
                    if (key == null || !key.startsWith(sourcePrefix)) {
                        continue;
                    }
                    if (record.value() == null) {
                        known.remove(key);
                    } else {
                        known.put(key, parseUpdatedAt(record.value()));
                    }
                }
                if (reachedEnd(consumer, endOffsets)) {
                    break;
                }
            }
            if (!reachedEnd(consumer, endOffsets)) {
                LOG.warn("Rechargement initial depuis {} incomplet après {} : état partiel possible", eventsTopic, POLL_LIMIT);
            }
            LOG.info("{} situation(s) active(s) rechargée(s) depuis {} pour {}", known.size(), eventsTopic, sourcePrefix);
            return Collections.unmodifiableMap(known);
        } catch (RuntimeException e) {
            LOG.warn("Rechargement initial depuis {} impossible ({})", eventsTopic, e.toString());
            throw e;
        }
    }

    private static boolean reachedEnd(KafkaConsumer<String, String> consumer, Map<TopicPartition, Long> endOffsets) {
        for (var entry : endOffsets.entrySet()) {
            if (consumer.position(entry.getKey()) < entry.getValue()) {
                return false;
            }
        }
        return true;
    }

    private Instant parseUpdatedAt(String payload) {
        try {
            var node = json.readTree(payload).get("updatedAt");
            if (node == null || node.isNull()) {
                return null;
            }
            return Instant.parse(node.asString());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
