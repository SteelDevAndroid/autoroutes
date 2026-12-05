package fr.autoroutes.supervision.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import fr.autoroutes.supervision.SupervisionProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

class RejectionPublisherTest {

    @Test
    void laValeurDuRejetEstUnJsonValideQuiPorteLeMotifEtLaProvenance() {
        var value = RejectionPublisher.describe(2, 41L, "evt\"1", RejectReason.values()[0], "eventTime", "simulated");

        var json = JsonMapper.builder().build().readTree(value);
        assertThat(json.path("failure_reason").asString()).isEqualTo(RejectReason.values()[0].name());
        assertThat(json.path("provenance").asString()).isEqualTo("simulated");
        assertThat(json.path("eventId").asString()).isEqualTo("evt\"1");
        assertThat(json.path("sourceOffset").asLong()).isEqualTo(41L);
    }

    @Test
    void sansProvenanceNiChampLaValeurResteValide() {
        var value = RejectionPublisher.describe(0, 0L, null, RejectReason.values()[0], null, null);

        var json = JsonMapper.builder().build().readTree(value);
        assertThat(json.has("provenance")).isFalse();
        assertThat(json.has("field")).isFalse();
    }

    @Test
    @SuppressWarnings("unchecked")
    void unEchecDePublicationIncrementeLeCompteurDeDefaut() {
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("Kafka coupé")));
        var props = mock(SupervisionProperties.class);
        when(props.kafka()).thenReturn(new SupervisionProperties.Kafka("toll-events", "toll-events.rejected"));
        var meters = new SimpleMeterRegistry();

        new RejectionPublisher(kafka, props, meters)
                .publish(0, 1L, "e-1", RejectReason.INVALID_JSON, null, "simulated");

        assertThat(meters.counter("toll.events.rejection.publish.failed").count()).isEqualTo(1.0);
    }
}
