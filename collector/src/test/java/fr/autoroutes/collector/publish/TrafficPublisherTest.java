package fr.autoroutes.collector.publish;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.autoroutes.collector.dir.DirSources;
import fr.autoroutes.collector.model.RawRecord;
import fr.autoroutes.collector.model.Rejection;
import fr.autoroutes.collector.source.FetchResult;
import java.net.URI;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

class TrafficPublisherTest {

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void unRejetVaDansLaDlqAvecSonMotifSansLeBrut() throws Exception {
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));
        var publisher = new TrafficPublisher(kafka, JsonMapper.builder().findAndAddModules().build(), new TopicNames("tra."),
                "observed", 5);
        var raw = new RawRecord(1, "dir-qtv", "X@t", "http://h/qtvDir.xml", null, "<siteMeasurements>SECRET_BRUT</siteMeasurements>");
        var rejection = Rejection.measurement("dir-qtv", "X@t", "MALFORMED_RECORD: XMLStreamException", "siteMeasurements");

        publisher.publish(DirSources.qtv(URI.create("http://h/")), new FetchResult(false, List.of(raw), List.of(),
                List.of(), List.of("dir-events:1"), List.of(), List.of(rejection), () -> { }));

        ArgumentCaptor<ProducerRecord> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka, atLeastOnce()).send(sent.capture());
        var byTopic = sent.getAllValues();
        assertThat(byTopic).extracting(ProducerRecord::topic)
                .containsExactly("tra.traffic-events", "tra.traffic-raw", "tra.traffic-measurements.dlq");
        assertThat(byTopic.getFirst().value()).as("tombstone").isNull();
        var dlq = (String) byTopic.getLast().value();
        assertThat(dlq).contains("\"failure_reason\":\"MALFORMED_RECORD: XMLStreamException\"")
                .contains("\"recordId\":\"X@t\"").doesNotContain("SECRET_BRUT");
    }

    @Test
    void lesNomsDeTopicsPortentLePrefixeEtLesRejetsFinissentParDlq() {
        var topics = new TopicNames("tra.");
        assertThat(List.of(topics.raw(), topics.measurements(), topics.events(), topics.sites(), topics.health()))
                .allSatisfy(t -> assertThat(t).startsWith("tra.traffic-"));
        assertThat(topics.measurementsDlq()).isEqualTo("tra.traffic-measurements.dlq");
        assertThat(topics.eventsDlq()).isEqualTo("tra.traffic-events.dlq");
        assertThat(new TopicNames(null).raw()).isEqualTo("traffic-raw");
    }
}
