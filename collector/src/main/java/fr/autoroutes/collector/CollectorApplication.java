package fr.autoroutes.collector;

import fr.autoroutes.collector.dir.DirEventsConnector;
import fr.autoroutes.collector.dir.DirQtvConnector;
import fr.autoroutes.collector.dir.DirSources;
import fr.autoroutes.collector.dir.DirTraficolorConnector;
import fr.autoroutes.collector.dir.InitialKnownEventsLoader;
import fr.autoroutes.collector.google.GoogleDirectionsClient;
import fr.autoroutes.collector.google.GoogleDirectionsConnector;
import fr.autoroutes.collector.google.GoogleSources;
import fr.autoroutes.collector.http.ConditionalFetcher;
import fr.autoroutes.collector.publish.TopicNames;
import fr.autoroutes.collector.publish.TrafficPublisher;
import fr.autoroutes.collector.runtime.CollectionScheduler;
import fr.autoroutes.collector.runtime.SourceRunner;
import fr.autoroutes.collector.source.SourceDescriptor;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.ArrayList;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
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
        return new TrafficPublisher(kafka, json, new TopicNames(properties.topicPrefix()), properties.provenance(),
                Math.max(1L, properties.ackTimeout().toSeconds()));
    }

    /**
     * Une source désactivée n'a pas de connecteur : aucune requête ne peut partir vers elle (critère 10).
     */
    @Bean
    CollectionScheduler collectionScheduler(CollectorProperties properties, TrafficPublisher publisher, Clock clock,
                                            MeterRegistry meters, KafkaProperties kafkaProperties, JsonMapper json) {
        var fetcher = new ConditionalFetcher(properties.http().connectTimeout(), properties.http().readTimeout(),
                properties.http().maxResponseBytes());
        var topics = new TopicNames(properties.topicPrefix());
        var runners = new ArrayList<SourceRunner>();
        var disabled = new ArrayList<SourceDescriptor>();
        var qtv = properties.sources().dirQtv();
        if (qtv.enabled()) {
            runners.add(new SourceRunner(new DirQtvConnector(fetcher, qtv.baseUrl()), publisher, qtv.checkInterval(),
                    properties.failure(), clock, qtv.staleAfter(), meters));
        } else {
            disabled.add(DirSources.qtv(qtv.baseUrl()));
        }
        var events = properties.sources().dirEvents();
        if (events.enabled()) {
            var knownLoader = new InitialKnownEventsLoader(kafkaProperties, topics.events(), DirSources.EVENTS, json);
            runners.add(new SourceRunner(new DirEventsConnector(fetcher, events.baseUrl(), events.snapshotInterval(),
                    events.maxFilesPerPass(), events.startupBackfill(), knownLoader::load), publisher,
                    events.checkInterval(), properties.failure(), clock, events.staleAfter(), meters));
        } else {
            disabled.add(DirSources.events(events.baseUrl()));
        }
        var dirif = properties.sources().dirEventsDirif();
        if (dirif.enabled()) {
            var knownLoader = new InitialKnownEventsLoader(kafkaProperties, topics.events(), DirSources.EVENTS_DIRIF,
                    json);
            runners.add(new SourceRunner(new DirEventsConnector(fetcher, DirSources.eventsDirif(dirif.baseUrl()),
                    dirif.baseUrl(), dirif.snapshotInterval(), dirif.maxFilesPerPass(), dirif.startupBackfill(),
                    knownLoader::load), publisher, dirif.checkInterval(), properties.failure(), clock,
                    dirif.staleAfter(), meters));
        } else {
            disabled.add(DirSources.eventsDirif(dirif.baseUrl()));
        }
        var traficolor = properties.sources().dirTraficolor();
        if (traficolor.enabled()) {
            runners.add(new SourceRunner(new DirTraficolorConnector(fetcher, traficolor.baseUrl(), traficolor.period()),
                    publisher, traficolor.checkInterval(), properties.failure(), clock, traficolor.staleAfter(), meters));
        } else {
            disabled.add(DirSources.traficolor(traficolor.baseUrl(), traficolor.period()));
        }
        var google = properties.sources().googleDirections();
        if (google.enabled()) {
            var googleClient = new GoogleDirectionsClient(google.warmUrl(), google.directionsUrl(),
                    properties.http().connectTimeout(), properties.http().readTimeout(),
                    properties.http().maxResponseBytes(), json);
            runners.add(new SourceRunner(new GoogleDirectionsConnector(googleClient, google.directionsUrl(),
                    google.checkInterval(), google.requestDelay(), json), publisher, google.checkInterval(),
                    properties.failure(), clock, google.staleAfter(), meters));
        } else {
            disabled.add(GoogleSources.directions(google.directionsUrl(), google.checkInterval()));
        }
        return new CollectionScheduler(runners, disabled, publisher, meters);
    }
}
