import { describe, expect, it } from 'vitest';
import { eventState, trafficEventFeatures } from './trafficEvents';
import type { TrafficEvent, TrafficEventRecord } from './trafficTypes';

const NOW = Date.parse('2026-12-25T16:34:00Z');

const record = (startedAt: string | null, expectedEndAt: string | null, longitude = 1): TrafficEventRecord => ({
  externalId: `r${longitude}`, version: 1, type: 'MaintenanceWorks', datexType: 'MaintenanceWorks', status: null, startedAt, expectedEndAt,
  locationType: 'Point', points: [{ latitude: 45, longitude }], roadRef: 'A7', prRef: null, direction: null, descriptions: null,
});
const event = (id: string, ...records: TrafficEventRecord[]): TrafficEvent => ({
  id, sourceId: 'dir-events', externalId: id, version: 1, severity: 'high', updatedAt: null, records, rawRecordId: null,
});

const PAST = record('2025-10-20T00:00:00Z', '2025-10-24T00:00:00Z', 1);
const CURRENT = record('2026-12-20T00:00:00Z', '2026-12-31T00:00:00Z', 2);
const FUTURE = record('2027-01-05T00:00:00Z', '2027-01-06T00:00:00Z', 3);

describe('trafficEvents', () => {
  it('derives the phase from the dates and picks the record that justifies it', () => {
    expect(eventState(event('a', PAST), NOW).phase).toBe('ended');
    expect(eventState(event('b', PAST, FUTURE), NOW)).toEqual({ phase: 'planned', record: FUTURE });
    expect(eventState(event('c', PAST, FUTURE, CURRENT), NOW)).toEqual({ phase: 'active', record: CURRENT });
  });

  it('keeps an event visible when its dates are missing or unreadable', () => {
    expect(eventState(event('a', record(null, null)), NOW).phase).toBe('active');
    expect(eventState(event('b', record('?', '?')), NOW).phase).toBe('active');
    expect(eventState(event('c'), NOW)).toEqual({ phase: 'active', record: undefined });
  });

  it('drops ended events from the map and flags planned ones', () => {
    const features = trafficEventFeatures([event('past', PAST), event('future', FUTURE), event('mixed', PAST, CURRENT)], NOW);
    expect(features.map((f) => ({ ...f.properties, longitude: f.geometry.coordinates[0] })))
      .toMatchObject([{ id: 'future', phase: 'planned', longitude: 3 }, { id: 'mixed', phase: 'active', longitude: 2 }]);
  });
});
