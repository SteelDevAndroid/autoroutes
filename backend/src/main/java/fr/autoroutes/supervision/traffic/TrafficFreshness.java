package fr.autoroutes.supervision.traffic;

/** Fraîcheur d'une mesure de trafic routier calculée à la lecture depuis {@code observedAt}. */
public enum TrafficFreshness {
    REALTIME,
    RECENT,
    DEGRADED,
    STALE
}
