package fr.autoroutes.supervision.traffic;

import fr.autoroutes.supervision.history.PartitionManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Accès JDBC au module trafic : écriture idempotente partitionnée et lectures enrichies par le référentiel de rattachement. */
@Repository
class TrafficRepository {

    record LatestMeasurementRow(
            String id,
            String sourceId,
            String siteId,
            String operator,
            String roadRef,
            String direction,
            Double latitude,
            Double longitude,
            String segmentId,
            String concessionId,
            String network,
            String matchMethod,
            Double matchConfidence,
            Instant observedAt,
            Instant publishedAt,
            Instant collectedAt,
            int periodSeconds,
            Double speedKmh,
            Integer flowVehPerHour,
            String trafficStatus) {
    }

    record SiteCoverageRow(
            String sourceId,
            String siteId,
            String network,
            String segmentId,
            Double matchConfidence,
            Instant observedAt,
            int periodSeconds) {
    }

    private final JdbcClient jdbc;
    private final PartitionManager partitions;
    private final JsonMapper json;

    TrafficRepository(JdbcClient jdbc, PartitionManager partitions, JsonMapper json) {
        this.jdbc = jdbc;
        this.partitions = partitions;
        this.json = json;
    }

    /**
     * Persiste une mesure de trafic de façon idempotente dans la table brute partitionnée, l'agrégat horaire et la table
     * de dernière valeur par station.
     *
     * @return {@code true} si la mesure est nouvelle (non déjà insérée)
     */
    @Transactional
    public boolean saveMeasurement(TrafficPayloads.MeasurementPayload m, Instant receivedAt) {
        partitions.ensure("traffic_measurement_6min", m.observedAt());
        partitions.ensure("traffic_measurement_hour", m.observedAt());

        int inserted = jdbc.sql("""
                        insert into traffic_measurement_6min (
                            id, source_id, source_record_id, measurement_site_id, observed_at, period_seconds,
                            published_at, collected_at, received_at, speed_kmh, flow_veh_per_hour, traffic_status, raw_record_id
                        ) values (
                            :id, :sourceId, :sourceRecordId, :siteId, :observedAt, :periodSeconds,
                            :publishedAt, :collectedAt, :receivedAt, :speedKmh, :flowVehPerHour, :trafficStatus, :rawRecordId
                        ) on conflict (id, observed_at) do nothing""")
                .param("id", m.id(), Types.VARCHAR)
                .param("sourceId", m.sourceId(), Types.VARCHAR)
                .param("sourceRecordId", m.sourceRecordId(), Types.VARCHAR)
                .param("siteId", m.measurementSiteId(), Types.VARCHAR)
                .param("observedAt", toOffset(m.observedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("periodSeconds", m.periodSeconds(), Types.INTEGER)
                .param("publishedAt", toOffset(m.publishedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("collectedAt", toOffset(m.collectedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("receivedAt", toOffset(receivedAt), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("speedKmh", m.speedKmh(), Types.DOUBLE)
                .param("flowVehPerHour", m.flowVehPerHour(), Types.INTEGER)
                .param("trafficStatus", m.trafficStatus(), Types.VARCHAR)
                .param("rawRecordId", m.rawRecordId(), Types.VARCHAR)
                .update();

        if (inserted > 0) {
            var hourBucket = m.observedAt().truncatedTo(ChronoUnit.HOURS);
            jdbc.sql("""
                            insert into traffic_measurement_hour (
                                source_id, measurement_site_id, bucket, sample_count, speed_sum, speed_count, flow_sum, flow_count
                            ) values (
                                :sourceId, :siteId, :bucket, 1, :speedSum, :speedCount, :flowSum, :flowCount
                            )
                            on conflict (source_id, measurement_site_id, bucket) do update set
                                sample_count = traffic_measurement_hour.sample_count + excluded.sample_count,
                                speed_sum    = traffic_measurement_hour.speed_sum + excluded.speed_sum,
                                speed_count  = traffic_measurement_hour.speed_count + excluded.speed_count,
                                flow_sum     = traffic_measurement_hour.flow_sum + excluded.flow_sum,
                                flow_count   = traffic_measurement_hour.flow_count + excluded.flow_count""")
                    .param("sourceId", m.sourceId(), Types.VARCHAR)
                    .param("siteId", m.measurementSiteId(), Types.VARCHAR)
                    .param("bucket", toOffset(hourBucket), Types.TIMESTAMP_WITH_TIMEZONE)
                    .param("speedSum", m.speedKmh() == null ? 0.0 : m.speedKmh(), Types.DOUBLE)
                    .param("speedCount", m.speedKmh() == null ? 0 : 1, Types.INTEGER)
                    .param("flowSum", m.flowVehPerHour() == null ? 0L : m.flowVehPerHour().longValue(), Types.BIGINT)
                    .param("flowCount", m.flowVehPerHour() == null ? 0 : 1, Types.INTEGER)
                    .update();
            jdbc.sql("""
                            insert into traffic_measurement_latest (
                                source_id, measurement_site_id, id, source_record_id, observed_at, period_seconds,
                                published_at, collected_at, received_at, speed_kmh, flow_veh_per_hour, traffic_status, raw_record_id
                            ) values (
                                :sourceId, :siteId, :id, :sourceRecordId, :observedAt, :periodSeconds,
                                :publishedAt, :collectedAt, :receivedAt, :speedKmh, :flowVehPerHour, :trafficStatus, :rawRecordId
                            )
                            on conflict (source_id, measurement_site_id) do update set
                                id = excluded.id,
                                source_record_id = excluded.source_record_id,
                                observed_at = excluded.observed_at,
                                period_seconds = excluded.period_seconds,
                                published_at = excluded.published_at,
                                collected_at = excluded.collected_at,
                                received_at = excluded.received_at,
                                speed_kmh = excluded.speed_kmh,
                                flow_veh_per_hour = excluded.flow_veh_per_hour,
                                traffic_status = excluded.traffic_status,
                                raw_record_id = excluded.raw_record_id
                            where excluded.observed_at > traffic_measurement_latest.observed_at""")
                    .param("sourceId", m.sourceId(), Types.VARCHAR)
                    .param("siteId", m.measurementSiteId(), Types.VARCHAR)
                    .param("id", m.id(), Types.VARCHAR)
                    .param("sourceRecordId", m.sourceRecordId(), Types.VARCHAR)
                    .param("observedAt", toOffset(m.observedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                    .param("periodSeconds", m.periodSeconds(), Types.INTEGER)
                    .param("publishedAt", toOffset(m.publishedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                    .param("collectedAt", toOffset(m.collectedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                    .param("receivedAt", toOffset(receivedAt), Types.TIMESTAMP_WITH_TIMEZONE)
                    .param("speedKmh", m.speedKmh(), Types.DOUBLE)
                    .param("flowVehPerHour", m.flowVehPerHour(), Types.INTEGER)
                    .param("trafficStatus", m.trafficStatus(), Types.VARCHAR)
                    .param("rawRecordId", m.rawRecordId(), Types.VARCHAR)
                    .update();
        }

        return inserted > 0;
    }

    @Transactional
    public void upsertSite(TrafficPayloads.SitePayload site, Instant updatedAt) {
        jdbc.sql("""
                        insert into traffic_site (
                            source_id, site_id, operator, road_ref, pr_start, pr_start_offset_m, pr_end, pr_end_offset_m,
                            direction, length_m, lanes, latitude, longitude, trafficolor_code, reference_version, updated_at
                        ) values (
                            :sourceId, :siteId, :operator, :roadRef, :prStart, :prStartOffsetM, :prEnd, :prEndOffsetM,
                            :direction, :lengthM, :lanes, :latitude, :longitude, :trafficolorCode, :referenceVersion, :updatedAt
                        )
                        on conflict (source_id, site_id) do update set
                            operator = excluded.operator,
                            road_ref = excluded.road_ref,
                            pr_start = excluded.pr_start,
                            pr_start_offset_m = excluded.pr_start_offset_m,
                            pr_end = excluded.pr_end,
                            pr_end_offset_m = excluded.pr_end_offset_m,
                            direction = excluded.direction,
                            length_m = excluded.length_m,
                            lanes = excluded.lanes,
                            latitude = excluded.latitude,
                            longitude = excluded.longitude,
                            trafficolor_code = excluded.trafficolor_code,
                            reference_version = excluded.reference_version,
                            updated_at = excluded.updated_at""")
                .param("sourceId", site.sourceId(), Types.VARCHAR)
                .param("siteId", site.siteId(), Types.VARCHAR)
                .param("operator", site.operator(), Types.VARCHAR)
                .param("roadRef", site.roadRef(), Types.VARCHAR)
                .param("prStart", site.prStart(), Types.VARCHAR)
                .param("prStartOffsetM", site.prStartOffsetM(), Types.INTEGER)
                .param("prEnd", site.prEnd(), Types.VARCHAR)
                .param("prEndOffsetM", site.prEndOffsetM(), Types.INTEGER)
                .param("direction", site.direction(), Types.VARCHAR)
                .param("lengthM", site.lengthM(), Types.INTEGER)
                .param("lanes", site.lanes(), Types.INTEGER)
                .param("latitude", site.position() == null ? null : site.position().latitude(), Types.DOUBLE)
                .param("longitude", site.position() == null ? null : site.position().longitude(), Types.DOUBLE)
                .param("trafficolorCode", site.trafficolorCode(), Types.VARCHAR)
                .param("referenceVersion", site.referenceVersion(), Types.VARCHAR)
                .param("updatedAt", toOffset(updatedAt), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    @Transactional
    public void upsertSiteMatches(List<TrafficPayloads.SiteMatch> matches) {
        for (var m : matches) {
            jdbc.sql("""
                            insert into traffic_site_match (
                                source_id, site_id, operator, axis, segment_id, concession_id, network,
                                match_method, reason, match_confidence, distance_m, offset_m, graph_version, ref_version
                            ) values (
                                :sourceId, :siteId, :operator, :axis, :segmentId, :concessionId, :network,
                                :method, :reason, :confidence, :distanceM, :offsetM, :graphVersion, :refVersion
                            )
                            on conflict (source_id, site_id) do update set
                                operator = excluded.operator,
                                axis = excluded.axis,
                                segment_id = excluded.segment_id,
                                concession_id = excluded.concession_id,
                                network = excluded.network,
                                match_method = excluded.match_method,
                                reason = excluded.reason,
                                match_confidence = excluded.match_confidence,
                                distance_m = excluded.distance_m,
                                offset_m = excluded.offset_m,
                                graph_version = excluded.graph_version,
                                ref_version = excluded.ref_version""")
                    .param("sourceId", m.sourceId(), Types.VARCHAR)
                    .param("siteId", m.siteId(), Types.VARCHAR)
                    .param("operator", m.operator(), Types.VARCHAR)
                    .param("axis", m.axis(), Types.VARCHAR)
                    .param("segmentId", m.segmentId(), Types.VARCHAR)
                    .param("concessionId", m.concessionId(), Types.VARCHAR)
                    .param("network", m.network(), Types.VARCHAR)
                    .param("method", m.matchMethod(), Types.VARCHAR)
                    .param("reason", m.reason(), Types.VARCHAR)
                    .param("confidence", m.matchConfidence(), Types.DOUBLE)
                    .param("distanceM", m.distanceM(), Types.DOUBLE)
                    .param("offsetM", m.offsetM(), Types.DOUBLE)
                    .param("graphVersion", m.graphVersion(), Types.VARCHAR)
                    .param("refVersion", m.refVersion(), Types.VARCHAR)
                    .update();
        }
    }

    @Transactional
    public void upsertEvent(TrafficPayloads.EventPayload event, Instant receivedAt) {
        var recordsJson = json.writeValueAsString(event.records() == null ? List.of() : event.records());
        jdbc.sql("""
                        insert into traffic_event (
                            id, source_id, external_id, version, severity, updated_at, received_at, raw_record_id, records_json
                        ) values (
                            :id, :sourceId, :externalId, :version, :severity, :updatedAt, :receivedAt, :rawRecordId,
                            cast(:recordsJson as jsonb)
                        )
                        on conflict (id) do update set
                            version = excluded.version,
                            severity = excluded.severity,
                            updated_at = excluded.updated_at,
                            received_at = excluded.received_at,
                            raw_record_id = excluded.raw_record_id,
                            records_json = excluded.records_json
                        where excluded.version >= traffic_event.version""")
                .param("id", event.id(), Types.VARCHAR)
                .param("sourceId", event.sourceId(), Types.VARCHAR)
                .param("externalId", event.externalId(), Types.VARCHAR)
                .param("version", event.version(), Types.INTEGER)
                .param("severity", event.severity(), Types.VARCHAR)
                .param("updatedAt", toOffset(event.updatedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("receivedAt", toOffset(receivedAt), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("rawRecordId", event.rawRecordId(), Types.VARCHAR)
                .param("recordsJson", recordsJson, Types.VARCHAR)
                .update();
    }

    @Transactional
    public int deleteEvent(String id) {
        return jdbc.sql("delete from traffic_event where id = :id")
                .param("id", id, Types.VARCHAR)
                .update();
    }

    @Transactional
    public void upsertSourceHealth(TrafficPayloads.SourceHealthPayload health, Instant updatedAt) {
        var src = health.source();
        long pubPeriod = src.publicationPeriod() == null ? 0L : src.publicationPeriod().getSeconds();
        Long retention = src.retentionAllowed() == null ? null : src.retentionAllowed().getSeconds();
        jdbc.sql("""
                        insert into traffic_source_health (
                            source_id, provider, url, licence, attribution, format_version, network,
                            publication_period_s, retention_allowed_s, status, last_attempt_at, last_success_at,
                            last_data_at, last_observed_at, last_error_at, last_error, consecutive_failures,
                            next_attempt_at, last_record_count, last_latency_ms, updated_at
                        ) values (
                            :sourceId, :provider, :url, :licence, :attribution, :formatVersion, :network,
                            :pubPeriod, :retention, :status, :lastAttemptAt, :lastSuccessAt,
                            :lastDataAt, :lastObservedAt, :lastErrorAt, :lastError, :consecutiveFailures,
                            :nextAttemptAt, :lastRecordCount, :lastLatencyMs, :updatedAt
                        )
                        on conflict (source_id) do update set
                            provider = excluded.provider,
                            url = excluded.url,
                            licence = excluded.licence,
                            attribution = excluded.attribution,
                            format_version = excluded.format_version,
                            network = excluded.network,
                            publication_period_s = excluded.publication_period_s,
                            retention_allowed_s = excluded.retention_allowed_s,
                            status = excluded.status,
                            last_attempt_at = excluded.last_attempt_at,
                            last_success_at = excluded.last_success_at,
                            last_data_at = excluded.last_data_at,
                            last_observed_at = excluded.last_observed_at,
                            last_error_at = excluded.last_error_at,
                            last_error = excluded.last_error,
                            consecutive_failures = excluded.consecutive_failures,
                            next_attempt_at = excluded.next_attempt_at,
                            last_record_count = excluded.last_record_count,
                            last_latency_ms = excluded.last_latency_ms,
                            updated_at = excluded.updated_at""")
                .param("sourceId", src.id(), Types.VARCHAR)
                .param("provider", src.provider(), Types.VARCHAR)
                .param("url", src.url(), Types.VARCHAR)
                .param("licence", src.licence(), Types.VARCHAR)
                .param("attribution", src.attribution(), Types.VARCHAR)
                .param("formatVersion", src.formatVersion(), Types.VARCHAR)
                .param("network", src.network() == null ? SiteMatchCsvParser.NON_CONCEDED : src.network(), Types.VARCHAR)
                .param("pubPeriod", pubPeriod, Types.BIGINT)
                .param("retention", retention, Types.BIGINT)
                .param("status", health.status(), Types.VARCHAR)
                .param("lastAttemptAt", toOffset(health.lastAttemptAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("lastSuccessAt", toOffset(health.lastSuccessAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("lastDataAt", toOffset(health.lastDataAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("lastObservedAt", toOffset(health.lastObservedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("lastErrorAt", toOffset(health.lastErrorAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("lastError", health.lastError(), Types.VARCHAR)
                .param("consecutiveFailures", health.consecutiveFailures(), Types.INTEGER)
                .param("nextAttemptAt", toOffset(health.nextAttemptAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("lastRecordCount", health.lastRecordCount(), Types.INTEGER)
                .param("lastLatencyMs", health.lastLatencyMs(), Types.BIGINT)
                .param("updatedAt", toOffset(updatedAt), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    public List<LatestMeasurementRow> findLatestMeasurements(String segmentId) {
        var sql = """
                select m.id, m.source_id, m.measurement_site_id,
                       coalesce(s.operator, sm.operator, s_ref.operator, sm_ref.operator) as operator,
                       coalesce(s.road_ref, sm.axis, s_ref.road_ref, sm_ref.axis) as road_ref,
                       coalesce(s.direction, s_ref.direction) as direction,
                       coalesce(s.latitude, s_ref.latitude) as latitude,
                       coalesce(s.longitude, s_ref.longitude) as longitude,
                       coalesce(sm.segment_id, sm_ref.segment_id) as segment_id,
                       coalesce(sm.concession_id, sm_ref.concession_id) as concession_id,
                       coalesce(sm.network, sm_ref.network, sh.network, 'NON_CONCEDED') as network,
                       coalesce(sm.match_method, sm_ref.match_method) as match_method,
                       coalesce(sm.match_confidence, sm_ref.match_confidence) as match_confidence,
                       m.observed_at, m.published_at, m.collected_at, m.period_seconds,
                       m.speed_kmh, m.flow_veh_per_hour, m.traffic_status
                from traffic_measurement_latest m
                left join traffic_site s on s.source_id = m.source_id and s.site_id = m.measurement_site_id
                left join traffic_site s_ref on m.source_id = 'dir-traficolor' and s_ref.source_id = 'dir-qtv' and s_ref.site_id = m.measurement_site_id
                left join traffic_site_match sm on sm.source_id = m.source_id and sm.site_id = m.measurement_site_id
                left join traffic_site_match sm_ref on m.source_id = 'dir-traficolor' and sm_ref.source_id = 'dir-qtv' and sm_ref.site_id = m.measurement_site_id
                left join traffic_source_health sh on sh.source_id = m.source_id
                """ + (segmentId != null ? "where coalesce(sm.segment_id, sm_ref.segment_id) = :segmentId " : "") + """
                order by m.source_id, m.measurement_site_id""";
        var spec = jdbc.sql(sql);
        if (segmentId != null) {
            spec = spec.param("segmentId", segmentId, Types.VARCHAR);
        }
        return spec.query((rs, rowNum) -> mapLatestMeasurement(rs)).list();
    }

    public int countSegmentMatches(String segmentId, double minConfidence) {
        Integer count = jdbc.sql("""
                        select count(*) from traffic_site_match
                        where segment_id = :segmentId and match_confidence >= :minConfidence""")
                .param("segmentId", segmentId, Types.VARCHAR)
                .param("minConfidence", minConfidence, Types.DOUBLE)
                .query(Integer.class)
                .single();
        return count == null ? 0 : count;
    }

    public List<String> findSiteIdsForSegment(String segmentId, double minConfidence) {
        return jdbc.sql("""
                        select site_id from traffic_site_match
                        where segment_id = :segmentId and match_confidence >= :minConfidence
                        order by match_confidence desc""")
                .param("segmentId", segmentId, Types.VARCHAR)
                .param("minConfidence", minConfidence, Types.DOUBLE)
                .query(String.class)
                .list();
    }

    public List<TrafficViews.EventView> findEvents() {
        var listType = json.getTypeFactory().constructCollectionType(List.class, TrafficPayloads.EventRecordPayload.class);
        return jdbc.sql("""
                        select id, source_id, external_id, version, severity, updated_at, raw_record_id, records_json
                        from traffic_event
                        order by updated_at desc nulls last, id""")
                .query((rs, rowNum) -> {
                    List<TrafficPayloads.EventRecordPayload> records = json.readValue(rs.getString("records_json"), listType);
                    return new TrafficViews.EventView(
                            rs.getString("id"),
                            rs.getString("source_id"),
                            rs.getString("external_id"),
                            rs.getInt("version"),
                            rs.getString("severity"),
                            toInstant(rs, "updated_at"),
                            records,
                            rs.getString("raw_record_id"));
                })
                .list();
    }

    public List<TrafficViews.SourceView> findSources() {
        return jdbc.sql("""
                        select source_id, provider, url, licence, attribution, format_version, network,
                               publication_period_s, retention_allowed_s, status, last_attempt_at, last_success_at,
                               last_data_at, last_observed_at, last_error_at, last_error, consecutive_failures,
                               next_attempt_at, last_record_count, last_latency_ms
                        from traffic_source_health
                        order by source_id""")
                .query((rs, rowNum) -> new TrafficViews.SourceView(
                        rs.getString("source_id"),
                        rs.getString("provider"),
                        rs.getString("url"),
                        rs.getString("licence"),
                        rs.getString("attribution"),
                        rs.getString("format_version"),
                        rs.getString("network"),
                        rs.getLong("publication_period_s"),
                        nullableLong(rs, "retention_allowed_s"),
                        rs.getString("status"),
                        toInstant(rs, "last_attempt_at"),
                        toInstant(rs, "last_success_at"),
                        toInstant(rs, "last_data_at"),
                        toInstant(rs, "last_observed_at"),
                        toInstant(rs, "last_error_at"),
                        rs.getString("last_error"),
                        rs.getInt("consecutive_failures"),
                        toInstant(rs, "next_attempt_at"),
                        rs.getInt("last_record_count"),
                        nullableLong(rs, "last_latency_ms")))
                .list();
    }

    public List<SiteCoverageRow> findSiteCoverageRows() {
        return jdbc.sql("""
                        with keys as (
                            select source_id, site_id from traffic_site_match
                            union
                            select source_id, site_id from traffic_site
                            union
                            select source_id, measurement_site_id as site_id from traffic_measurement_latest
                        )
                        select k.source_id, k.site_id,
                               coalesce(sm.network, sh.network,
                                        case when sm.concession_id is not null then 'CONCEDED' else 'NON_CONCEDED' end) as network,
                               sm.segment_id,
                               sm.match_confidence,
                               m.observed_at,
                               coalesce(m.period_seconds, sh.publication_period_s::integer, 360) as period_seconds
                        from keys k
                        left join traffic_site_match sm on sm.source_id = k.source_id and sm.site_id = k.site_id
                        left join traffic_source_health sh on sh.source_id = k.source_id
                        left join traffic_measurement_latest m on m.source_id = k.source_id and m.measurement_site_id = k.site_id""")
                .query((rs, rowNum) -> new SiteCoverageRow(
                        rs.getString("source_id"),
                        rs.getString("site_id"),
                        rs.getString("network"),
                        rs.getString("segment_id"),
                        nullableDouble(rs, "match_confidence"),
                        toInstant(rs, "observed_at"),
                        rs.getInt("period_seconds")))
                .list();
    }

    public List<TrafficViews.HistoryPointView> findHistory6Min(List<String> siteIds, String sourceId,
                                                               Instant from, Instant to,
                                                               TrafficFreshnessPolicy freshness, Instant now) {
        if (siteIds.isEmpty()) {
            return List.of();
        }
        var sql = """
                select observed_at,
                       avg(speed_kmh) filter (where speed_kmh is not null) as speed_kmh,
                       avg(flow_veh_per_hour::double precision) filter (where flow_veh_per_hour is not null) as flow_veh,
                       count(*)::integer as sample_count,
                       max(period_seconds)::integer as period_seconds
                from traffic_measurement_6min
                where measurement_site_id in (:siteIds)
                  and observed_at >= :from and observed_at < :to
                """ + (sourceId != null ? " and source_id = :sourceId " : "") + """
                group by observed_at
                order by observed_at""";
        var spec = jdbc.sql(sql)
                .param("siteIds", siteIds)
                .param("from", toOffset(from), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("to", toOffset(to), Types.TIMESTAMP_WITH_TIMEZONE);
        if (sourceId != null) {
            spec = spec.param("sourceId", sourceId, Types.VARCHAR);
        }
        return spec.query((rs, rowNum) -> {
            var bucket = toInstant(rs, "observed_at");
            int period = rs.getInt("period_seconds");
            return new TrafficViews.HistoryPointView(
                    bucket,
                    nullableDouble(rs, "speed_kmh"),
                    nullableDouble(rs, "flow_veh"),
                    rs.getInt("sample_count"),
                    freshness.evaluate(bucket, period, now),
                    "OBSERVED");
        }).list();
    }

    public List<TrafficViews.HistoryPointView> findHistoryHour(List<String> siteIds, String sourceId,
                                                               Instant from, Instant to,
                                                               TrafficFreshnessPolicy freshness, Instant now) {
        if (siteIds.isEmpty()) {
            return List.of();
        }
        var sql = """
                select bucket,
                       case when sum(speed_count) > 0 then sum(speed_sum) / sum(speed_count) else null end as speed_kmh,
                       case when sum(flow_count) > 0 then sum(flow_sum)::double precision / sum(flow_count) else null end as flow_veh,
                       sum(sample_count)::integer as sample_count
                from traffic_measurement_hour
                where measurement_site_id in (:siteIds)
                  and bucket >= :from and bucket < :to
                """ + (sourceId != null ? " and source_id = :sourceId " : "") + """
                group by bucket
                order by bucket""";
        var spec = jdbc.sql(sql)
                .param("siteIds", siteIds)
                .param("from", toOffset(from), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("to", toOffset(to), Types.TIMESTAMP_WITH_TIMEZONE);
        if (sourceId != null) {
            spec = spec.param("sourceId", sourceId, Types.VARCHAR);
        }
        return spec.query((rs, rowNum) -> {
            var bucket = toInstant(rs, "bucket");
            return new TrafficViews.HistoryPointView(
                    bucket,
                    nullableDouble(rs, "speed_kmh"),
                    nullableDouble(rs, "flow_veh"),
                    rs.getInt("sample_count"),
                    freshness.evaluate(bucket, 3600, now),
                    "OBSERVED");
        }).list();
    }

    private static LatestMeasurementRow mapLatestMeasurement(ResultSet rs) throws SQLException {
        return new LatestMeasurementRow(
                rs.getString("id"),
                rs.getString("source_id"),
                rs.getString("measurement_site_id"),
                rs.getString("operator"),
                rs.getString("road_ref"),
                rs.getString("direction"),
                nullableDouble(rs, "latitude"),
                nullableDouble(rs, "longitude"),
                rs.getString("segment_id"),
                rs.getString("concession_id"),
                rs.getString("network"),
                rs.getString("match_method"),
                nullableDouble(rs, "match_confidence"),
                toInstant(rs, "observed_at"),
                toInstant(rs, "published_at"),
                toInstant(rs, "collected_at"),
                rs.getInt("period_seconds"),
                nullableDouble(rs, "speed_kmh"),
                nullableInt(rs, "flow_veh_per_hour"),
                rs.getString("traffic_status"));
    }

    private static OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant toInstant(ResultSet rs, String col) throws SQLException {
        var odt = rs.getObject(col, OffsetDateTime.class);
        return odt == null ? null : odt.toInstant();
    }

    private static Double nullableDouble(ResultSet rs, String col) throws SQLException {
        var n = (Number) rs.getObject(col);
        return n == null ? null : n.doubleValue();
    }

    private static Integer nullableInt(ResultSet rs, String col) throws SQLException {
        var n = (Number) rs.getObject(col);
        return n == null ? null : n.intValue();
    }

    private static Long nullableLong(ResultSet rs, String col) throws SQLException {
        var n = (Number) rs.getObject(col);
        return n == null ? null : n.longValue();
    }
}
