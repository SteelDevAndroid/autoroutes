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
        var sent = new ArrayList<CompletableFuture<?>>();
        var id = source.id();
        // Les retraits d'abord : une situation retirée puis revenue dans le même passage reste présente.
        result.removedEventIds().forEach(key -> sent.add(send(topics.events(), key, null, id)));
        result.raw().forEach(r -> sent.add(send(topics.raw(), id, r, id)));
        result.sites().forEach(s -> sent.add(send(topics.sites(), id + ":" + s.siteId(), s, id)));
        result.measurements().forEach(m -> sent.add(send(topics.measurements(), m.measurementSiteId(), m, id)));
        result.events().forEach(e -> sent.add(send(topics.events(), e.id(), e, id)));
        result.rejections().forEach(r -> sent.add(send(dlqOf(r), r.recordId(), r, id)));
        CompletableFuture.allOf(sent.toArray(CompletableFuture[]::new)).get(ackTimeoutSeconds, TimeUnit.SECONDS);
    }

    public void publishHealth(SourceHealth health) throws Exception {
        send(topics.health(), health.source().id(), health, health.source().id()).get(ackTimeoutSeconds, TimeUnit.SECONDS);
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
        var record = new ProducerRecord<>(topic, key, value == null ? null : json.writeValueAsString(value));
        record.headers().add(PROVENANCE, provenance.getBytes(StandardCharsets.UTF_8));
        record.headers().add(SOURCE, sourceId.getBytes(StandardCharsets.UTF_8));
        return kafka.send(record);
    }
}
