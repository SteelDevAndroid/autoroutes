-- Index complémentaires sur tables partitionnées et quarantaine pour supprimer les parcours séquentiels (P1-B2 / P1-B5).

create index if not exists station_quarter_bucket on station_quarter (bucket);
create index if not exists station_hour_bucket on station_hour (bucket);
create index if not exists od_hour_bucket on od_hour (bucket);
create index if not exists od_hour_destination_bucket on od_hour (destination_id, bucket);
create index if not exists traffic_measurement_6min_site_id on traffic_measurement_6min (measurement_site_id, observed_at desc);
create index if not exists traffic_measurement_hour_site_id on traffic_measurement_hour (measurement_site_id, bucket);
create index if not exists quarantined_event_pending_station on quarantined_event (station_name) where status = 'PENDING';
