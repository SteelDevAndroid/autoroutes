package fr.autoroutes.collector.publish;

import fr.autoroutes.collector.model.Rejection;
import fr.autoroutes.collector.model.SourceHealth;
import fr.autoroutes.collector.source.FetchResult;
import fr.autoroutes.collector.source.SourceDescriptor;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publie un passage dans Kafka et attend l'accusé de chaque message : le connecteur n'avance son état qu'après, si
 * bien qu'une panne Kafka fait relire le document au passage suivant. Valeurs en JSON avec {@code schemaVersion},
 * lisibles en SQL par Kafka SQL Explorer sans registre de schémas ; en-têtes {@code x-provenance} et {@code x-source}
 * sur chaque message.
 */
public class TrafficPublisher {

    static final String PROVENANCE = "x-provenance";
    static final String SOURCE = "x-source";
    static final int PUBLISH_CHUNK_SIZE = 250;
    static final int MAX_RECORD_BYTES = 900_000;
    private static final long HEALTH_TIMEOUT_SECONDS = 5L;

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final TopicNames topics;
    private final String provenance;
    private final long ackTimeoutSeconds;

    public TrafficPublisher(KafkaTemplate<String, String> kafka, JsonMapper json, TopicNames topics, String provenance,
                            long ackTimeoutSeconds) {
        this.kafka = kafka;
        this.json = json;
        this.topics = topics;
        this.provenance = provenance;
        this.ackTimeoutSeconds = ackTimeoutSeconds;
    }

    public void publish(SourceDescriptor source, FetchResult result) throws Exception {
        var sent = new ArrayList<CompletableFuture<?>>(PUBLISH_CHUNK_SIZE);
        var id = source.id();
        // Les retraits d'abord : une situation retirée puis revenue dans le même passage reste présente.
        for (var key : result.removedEventIds()) {
            enqueueAndFlushIfNeeded(sent, send(topics.events(), key, null, id));
        }
        for (var raw : result.raw()) {
            var payload = json.writeValueAsString(raw);
            if (payload.getBytes(StandardCharsets.UTF_8).length > MAX_RECORD_BYTES) {
                var rejection = Rejection.measurement(id, raw.recordId(), "RECORD_TOO_LARGE", "raw");
                enqueueAndFlushIfNeeded(sent, send(dlqOf(rejection), rejection.recordId(), rejection, id));
            } else {
                enqueueAndFlushIfNeeded(sent, sendRawJson(topics.raw(), id, payload, id));
            }
        }
        for (var site : result.sites()) {
            enqueueAndFlushIfNeeded(sent, send(topics.sites(), id + ":" + site.siteId(), site, id));
        }
        for (var measurement : result.measurements()) {
            enqueueAndFlushIfNeeded(sent, send(topics.measurements(), measurement.measurementSiteId(), measurement, id));
        }
        for (var event : result.events()) {
            enqueueAndFlushIfNeeded(sent, send(topics.events(), event.id(), event, id));
        }
        for (var rejection : result.rejections()) {
            enqueueAndFlushIfNeeded(sent, send(dlqOf(rejection), rejection.recordId(), rejection, id));
        }
        flushBatch(sent);
    }

    private void enqueueAndFlushIfNeeded(List<CompletableFuture<?>> sent, CompletableFuture<?> future) throws Exception {
        sent.add(future);
        if (sent.size() >= PUBLISH_CHUNK_SIZE) {
            flushBatch(sent);
        }
    }

    private void flushBatch(List<CompletableFuture<?>> sent) throws Exception {
        if (sent.isEmpty()) {
            return;
        }
        CompletableFuture.allOf(sent.toArray(CompletableFuture[]::new)).get(ackTimeoutSeconds, TimeUnit.SECONDS);
        sent.clear();
    }

    public void publishHealth(SourceHealth health) throws Exception {
        long timeout = Math.min(ackTimeoutSeconds, HEALTH_TIMEOUT_SECONDS);
        send(topics.health(), health.source().id(), health, health.source().id()).get(timeout, TimeUnit.SECONDS);
    }

    List<String> allTopics() {
        return List.of(topics.raw(), topics.measurements(), topics.events(), topics.sites(), topics.health(),
                topics.measurementsDlq(), topics.eventsDlq());
    }

    private String dlqOf(Rejection rejection) {
        return "event".equals(rejection.kind()) ? topics.eventsDlq() : topics.measurementsDlq();
    }

    /** {@code value} nul : tombstone, qui retire la clé du topic compacté. */
    private CompletableFuture<?> send(String topic, String key, Object value, String sourceId) {
        return sendRawJson(topic, key, value == null ? null : json.writeValueAsString(value), sourceId);
    }

    private CompletableFuture<?> sendRawJson(String topic, String key, String serialized, String sourceId) {
        var record = new ProducerRecord<>(topic, key, serialized);
        record.headers().add(PROVENANCE, provenance.getBytes(StandardCharsets.UTF_8));
        record.headers().add(SOURCE, sourceId.getBytes(StandardCharsets.UTF_8));
        return kafka.send(record);
    }
}
