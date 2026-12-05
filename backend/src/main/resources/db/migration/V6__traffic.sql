-- Trafic routier multi-sources (phase 4, ADR 0001). Tables séparées du péage (toll_* / station_*).

create table traffic_site (
    source_id          text             not null,
    site_id            text             not null,
    operator           text,
    road_ref           text,
    pr_start           text,
    pr_start_offset_m  integer,
    pr_end             text,
    pr_end_offset_m    integer,
    direction          text,
    length_m           integer,
    lanes              integer,
    latitude           double precision,
    longitude          double precision,
    trafficolor_code   text,
    reference_version  text,
    updated_at         timestamptz      not null default now(),
    primary key (source_id, site_id)
);

create table traffic_site_match (
    source_id          text             not null,
    site_id            text             not null,
    operator           text,
    axis               text,
    segment_id         text,
    concession_id      text,
    network            text             not null,
    match_method       text,
    reason             text,
    match_confidence   double precision,
    distance_m         double precision,
    offset_m           double precision,
    graph_version      text,
    ref_version        text,
    primary key (source_id, site_id)
);

create index traffic_site_match_segment on traffic_site_match (segment_id) where segment_id is not null;

create table traffic_measurement_6min (
    id                  text             not null,
    source_id           text             not null,
    source_record_id    text             not null,
    measurement_site_id text             not null,
    observed_at         timestamptz      not null,
    period_seconds      integer          not null,
    published_at        timestamptz,
    collected_at        timestamptz      not null,
    received_at         timestamptz      not null default now(),
    speed_kmh           double precision,
    flow_veh_per_hour   integer,
    traffic_status      text,
    raw_record_id       text,
    primary key (id, observed_at)
) partition by range (observed_at);

create index traffic_measurement_6min_site on traffic_measurement_6min (source_id, measurement_site_id, observed_at desc);

-- Dernière mesure connue par station : évite de scanner 30 partitions journalières sur /measurements et /coverage.
create table traffic_measurement_latest (
    source_id           text             not null,
    measurement_site_id text             not null,
    id                  text             not null,
    source_record_id    text             not null,
    observed_at         timestamptz      not null,
    period_seconds      integer          not null,
    published_at        timestamptz,
    collected_at        timestamptz      not null,
    received_at         timestamptz      not null,
    speed_kmh           double precision,
    flow_veh_per_hour   integer,
    traffic_status      text,
    raw_record_id       text,
    primary key (source_id, measurement_site_id)
);

create table traffic_measurement_hour (
    source_id           text             not null,
    measurement_site_id text             not null,
    bucket              timestamptz      not null,
    sample_count        integer          not null,
    speed_sum           double precision not null,
    speed_count         integer          not null,
    flow_sum            bigint           not null,
    flow_count          integer          not null,
    primary key (source_id, measurement_site_id, bucket)
) partition by range (bucket);

create table traffic_event (
    id             text        not null primary key,
    source_id      text        not null,
    external_id    text        not null,
    version        integer     not null,
    severity       text,
    updated_at     timestamptz,
    received_at    timestamptz not null default now(),
    raw_record_id  text,
    records_json   jsonb       not null
);

create index traffic_event_source on traffic_event (source_id);

create table traffic_source_health (
    source_id            text        not null primary key,
    provider             text        not null,
    url                  text,
    licence              text,
    attribution          text,
    format_version       text,
    network              text        not null,
    publication_period_s bigint      not null,
    retention_allowed_s  bigint,
    status               text        not null,
    last_attempt_at      timestamptz,
    last_success_at      timestamptz,
    last_data_at         timestamptz,
    last_observed_at     timestamptz,
    last_error_at        timestamptz,
    last_error           text,
    consecutive_failures integer     not null,
    next_attempt_at      timestamptz,
    last_record_count    integer     not null,
    last_latency_ms      bigint,
    updated_at           timestamptz not null default now()
);
