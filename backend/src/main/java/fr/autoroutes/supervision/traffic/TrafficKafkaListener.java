package fr.autoroutes.supervision.traffic;

import fr.autoroutes.supervision.SupervisionProperties;
import fr.autoroutes.supervision.diffusion.StreamBroadcaster;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Consommation idempotente des topics Kafka du collecteur trafic vers PostgreSQL et le flux SSE. */
@Component
@ConditionalOnProperty(name = "supervision.traffic.enabled", havingValue = "true", matchIfMissing = true)
class TrafficKafkaListener {

    private static final Logger LOG = LoggerFactory.getLogger(TrafficKafkaListener.class);
    private static final Duration MAX_FUTURE_SKEW = Duration.ofMinutes(15);

    private final JsonMapper json;
    private final TrafficRepository repository;
    private final StreamBroadcaster broadcaster;
    private final TrafficSseBatcher sseBatcher;
    private final SupervisionProperties properties;
    private final Clock clock;
    private final MeterRegistry meters;

    TrafficKafkaListener(JsonMapper json, TrafficRepository repository, StreamBroadcaster broadcaster,
                         TrafficSseBatcher sseBatcher, SupervisionProperties properties,
                         Clock clock, MeterRegistry meters) {
        this.json = json;
        this.repository = repository;
        this.broadcaster = broadcaster;
        this.sseBatcher = sseBatcher;
        this.properties = properties;
        this.clock = clock;
        this.meters = meters;
    }

    @KafkaListener(id = "traffic-measurements", groupId = "autoroutes-supervision-traffic-measurements",
            topics = "${supervision.traffic.topic-prefix:tra.}traffic-measurements",
            containerFactory = "trafficKafkaListenerContainerFactory")
    void onMeasurement(ConsumerRecord<String, String> record) {
        if (record.value() == null) {
            return;
        }
        TrafficPayloads.MeasurementPayload m;
        try {
            m = json.readValue(record.value(), TrafficPayloads.MeasurementPayload.class);
        } catch (JacksonException e) {
            invalid("measurement", e);
            return;
        }
        if (isBlank(m.id()) || isBlank(m.sourceId()) || isBlank(m.sourceRecordId())
                || isBlank(m.measurementSiteId()) || m.observedAt() == null || m.collectedAt() == null) {
            invalid("measurement", null);
            return;
        }
        var now = clock.instant();
        var oldestAllowed = now.minus(properties.traffic().measurementRetention());
        var newestAllowed = now.plus(MAX_FUTURE_SKEW);
        if (m.observedAt().isBefore(oldestAllowed) || m.observedAt().isAfter(newestAllowed)) {
            meters.counter("traffic.ingestion.out_of_retention").increment();
            return;
        }
        if (repository.saveMeasurement(m, now)) {
            sseBatcher.enqueue(new TrafficViews.MeasurementDelta(
                    m.id(), m.sourceId(), m.measurementSiteId(), m.observedAt(), m.periodSeconds(),
                    m.speedKmh(), m.flowVehPerHour(), m.trafficStatus(), natureOf(record)));
        }
    }

    @KafkaListener(id = "traffic-events", groupId = "autoroutes-supervision-traffic-events",
            topics = "${supervision.traffic.topic-prefix:tra.}traffic-events",
            containerFactory = "trafficKafkaListenerContainerFactory")
    void onEvent(ConsumerRecord<String, String> record) {
        if (record.value() == null) {
            var key = record.key();
            if (!isBlank(key) && repository.deleteEvent(key) > 0) {
                broadcaster.publishTraffic("traffic-event",
                        new TrafficViews.EventDelta(key, sourceFromKey(key), Boolean.TRUE, null));
            }
            return;
        }
        TrafficPayloads.EventPayload event;
        try {
            event = json.readValue(record.value(), TrafficPayloads.EventPayload.class);
        } catch (JacksonException e) {
            invalid("event", e);
            return;
        }
        if (isBlank(event.id()) || isBlank(event.sourceId()) || isBlank(event.externalId())) {
            invalid("event", null);
            return;
        }
        repository.upsertEvent(event, clock.instant());
        var view = new TrafficViews.EventView(event.id(), event.sourceId(), event.externalId(), event.version(),
                event.severity(), event.updatedAt(), event.records(), event.rawRecordId());
        broadcaster.publishTraffic("traffic-event",
                new TrafficViews.EventDelta(event.id(), event.sourceId(), null, view));
    }

    @KafkaListener(id = "traffic-sites", groupId = "autoroutes-supervision-traffic-sites",
            topics = "${supervision.traffic.topic-prefix:tra.}traffic-sites",
            containerFactory = "trafficKafkaListenerContainerFactory")
    void onSite(ConsumerRecord<String, String> record) {
        if (record.value() == null) {
            return;
        }
        TrafficPayloads.SitePayload site;
        try {
            site = json.readValue(record.value(), TrafficPayloads.SitePayload.class);
        } catch (JacksonException e) {
            invalid("site", e);
            return;
        }
        if (isBlank(site.sourceId()) || isBlank(site.siteId())) {
            invalid("site", null);
            return;
        }
        repository.upsertSite(site, clock.instant());
    }

    @KafkaListener(id = "traffic-source-health", groupId = "autoroutes-supervision-traffic-health",
            topics = "${supervision.traffic.topic-prefix:tra.}traffic-source-health",
            containerFactory = "trafficKafkaListenerContainerFactory")
    void onSourceHealth(ConsumerRecord<String, String> record) {
        if (record.value() == null) {
            return;
        }
        TrafficPayloads.SourceHealthPayload health;
        try {
            health = json.readValue(record.value(), TrafficPayloads.SourceHealthPayload.class);
        } catch (JacksonException e) {
            invalid("source-health", e);
            return;
        }
        if (health.source() == null || isBlank(health.source().id())
                || isBlank(health.source().provider()) || isBlank(health.status())) {
            invalid("source-health", null);
            return;
        }
        repository.upsertSourceHealth(health, clock.instant());
        broadcaster.publishTraffic("traffic-source", toSourceView(health));
    }

    private void invalid(String kind, Exception cause) {
        meters.counter("traffic.ingestion.invalid", "kind", kind).increment();
        if (cause == null) {
            LOG.warn("Message trafic {} ignoré : champs obligatoires manquants", kind);
        } else {
            LOG.warn("Message trafic {} illisible ignoré : {}", kind, cause.getMessage());
        }
    }

    private static TrafficViews.SourceView toSourceView(TrafficPayloads.SourceHealthPayload h) {
        var s = h.source();
        return new TrafficViews.SourceView(
                s.id(), s.provider(), s.url(), s.licence(), s.attribution(), s.formatVersion(),
                s.network() == null ? SiteMatchCsvParser.NON_CONCEDED : s.network(),
                s.publicationPeriod() == null ? 0L : s.publicationPeriod().getSeconds(),
                s.retentionAllowed() == null ? null : s.retentionAllowed().getSeconds(),
                h.status(), h.lastAttemptAt(), h.lastSuccessAt(), h.lastDataAt(), h.lastObservedAt(),
                h.lastErrorAt(), h.lastError(), h.consecutiveFailures(), h.nextAttemptAt(),
                h.lastRecordCount(), h.lastLatencyMs());
    }

    private static String natureOf(ConsumerRecord<String, String> record) {
        var header = record.headers().lastHeader("x-provenance");
        if (header == null || header.value() == null) {
            return "OBSERVED";
        }
        var value = new String(header.value(), StandardCharsets.UTF_8).strip();
        return "simulated".equalsIgnoreCase(value) ? "SIMULATED" : "OBSERVED";
    }

    private static String sourceFromKey(String key) {
        int colon = key.indexOf(':');
        return colon > 0 ? key.substring(0, colon) : null;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
