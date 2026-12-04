package fr.autoroutes.collector.source;

import java.time.Clock;

/** Ce que le cadre de collecte confie au connecteur à chaque passage. */
public record FetchContext(Clock clock) {
}
