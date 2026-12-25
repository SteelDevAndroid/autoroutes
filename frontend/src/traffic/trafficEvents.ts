import type { Feature, Point } from 'geojson';
import type { TrafficEvent, TrafficEventRecord } from './trafficTypes';

export type EventPhase = 'planned' | 'active' | 'ended';

function recordPhase(record: TrafficEventRecord, now: number): EventPhase {
  // Date absente ou illisible : comparaison fausse avec NaN, l'événement reste « en cours » plutôt que masqué.
  if (Date.parse(record.expectedEndAt ?? '') <= now) return 'ended';
  if (Date.parse(record.startedAt ?? '') > now) return 'planned';
  return 'active';
}

/**
 * Bison Futé laisse dans son agrégat des situations terminées et des chantiers à venir : seules leurs dates le disent.
 * Une situation est en cours si l'un de ses enregistrements l'est ; `record` est celui qui justifie la phase.
 */
export function eventState(event: TrafficEvent, now: number = Date.now()): { readonly phase: EventPhase; readonly record: TrafficEventRecord | undefined } {
  for (const phase of ['active', 'planned', 'ended'] as const) {
    const record = event.records.find((r) => recordPhase(r, now) === phase);
    if (record !== undefined) return { phase, record };
  }
  return { phase: 'active', record: undefined };
}

/** Points de la carte : les événements terminés n'y figurent pas, les événements prévus portent leur phase. */
export function trafficEventFeatures(events: readonly TrafficEvent[], now: number): Feature<Point>[] {
  const features: Feature<Point>[] = [];
  for (const event of events) {
    const { phase, record } = eventState(event, now);
    if (phase === 'ended') continue;
    const point = record?.points?.[0] ?? event.records.flatMap((r) => r.points ?? [])[0];
    if (point === undefined) continue;
    features.push({
      type: 'Feature',
      geometry: { type: 'Point', coordinates: [point.longitude, point.latitude] },
      properties: {
        id: event.id,
        severity: (event.severity ?? 'medium').toLowerCase(),
        type: record?.type ?? 'OTHER',
        phase,
      },
    });
  }
  return features;
}
