package fr.autoroutes.collector;

import fr.autoroutes.collector.dir.DirEventsConnector;
import fr.autoroutes.collector.dir.DirQtvConnector;
import fr.autoroutes.collector.dir.DirSources;
import fr.autoroutes.collector.http.ConditionalFetcher;
import fr.autoroutes.collector.publish.TopicNames;
import fr.autoroutes.collector.publish.TrafficPublisher;
import fr.autoroutes.collector.runtime.CollectionScheduler;
import fr.autoroutes.collector.runtime.SourceRunner;
import fr.autoroutes.collector.source.SourceDescriptor;
import java.time.Clock;
import java.util.ArrayList;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import tools.jackson.databind.json.JsonMapper;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class CollectorApplication {

    public static void main(String[] args) {
        SpringApplication.run(CollectorApplication.class, args);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    TrafficPublisher trafficPublisher(KafkaTemplate<String, String> kafka, JsonMapper json, CollectorProperties properties) {
        return new TrafficPublisher(kafka, json, new TopicNames(properties.topicPrefix()), properties.provenance(), 60);
    }

    /**
     * Une source désactivée n'a pas de connecteur : aucune requête ne peut partir vers elle (critère 10).
     */
    @Bean
    CollectionScheduler collectionScheduler(CollectorProperties properties, TrafficPublisher publisher, Clock clock) {
        var fetcher = new ConditionalFetcher(properties.http().connectTimeout(), properties.http().readTimeout());
        var runners = new ArrayList<SourceRunner>();
        var disabled = new ArrayList<SourceDescriptor>();
        var qtv = properties.sources().dirQtv();
        if (qtv.enabled()) {
            runners.add(new SourceRunner(new DirQtvConnector(fetcher, qtv.baseUrl()), publisher, qtv.checkInterval(),
                    properties.failure(), clock));
        } else {
            disabled.add(DirSources.qtv(qtv.baseUrl()));
        }
        var events = properties.sources().dirEvents();
        if (events.enabled()) {
            runners.add(new SourceRunner(new DirEventsConnector(fetcher, events.baseUrl(), events.snapshotInterval(),
                    events.maxFilesPerPass(), events.startupBackfill()), publisher, events.checkInterval(),
                    properties.failure(), clock));
        } else {
            disabled.add(DirSources.events(events.baseUrl()));
        }
        return new CollectionScheduler(runners, disabled, publisher);
    }
}
