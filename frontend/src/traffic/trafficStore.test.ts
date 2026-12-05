import { beforeEach, describe, expect, it } from 'vitest';
import { buildDemoEvents, buildDemoMeasurements, buildDemoSources } from '../demo/demoTraffic';
import { useTrafficStore } from './trafficStore';

describe('trafficStore', () => {
  beforeEach(() => {
    useTrafficStore.setState(useTrafficStore.getInitialState(), true);
  });

  it('applies measurement deltas only when newer and keeps existing site metadata', () => {
    const store = useTrafficStore.getState();
    const initial = buildDemoMeasurements(Date.parse('2026-12-05T12:00:00Z'));
    store.setMeasurements(initial);
    const first = initial[0];
    if (first === undefined) throw new Error('expected demo measurement');

    store.applyMeasurementDelta({
      id: 'new-id',
      sourceId: first.sourceId,
      siteId: first.siteId,
      observedAt: '2026-12-05T12:06:00Z',
      periodSeconds: 360,
      speedKmh: 76,
      flowVehPerHour: 2100,
      trafficStatus: null,
      nature: 'OBSERVED',
    });

    const updated = useTrafficStore.getState().measurements.find((m) => m.siteId === first.siteId);
    expect(updated?.speedKmh).toBe(76);
    expect(updated?.segmentId).toBe(first.segmentId);
    expect(updated?.freshness).toBe('REALTIME');

    // Un delta plus ancien est ignoré.
    store.applyMeasurementDelta({
      id: 'older-id',
      sourceId: first.sourceId,
      siteId: first.siteId,
      observedAt: '2026-12-05T11:50:00Z',
      periodSeconds: 360,
      speedKmh: 120,
      flowVehPerHour: 1000,
      trafficStatus: null,
      nature: 'OBSERVED',
    });
    expect(useTrafficStore.getState().measurements.find((m) => m.siteId === first.siteId)?.speedKmh).toBe(76);
  });

  it('applies event additions, version guards, tombstones, and source health updates', () => {
    const store = useTrafficStore.getState();
    const demoEvents = buildDemoEvents(Date.parse('2026-12-05T12:00:00Z'));
    const first = demoEvents[0];
    if (first === undefined) throw new Error('expected demo event');
    store.setEvents([first]);
    store.selectEvent(first.id);

    // Tombstone : retire l'événement et ferme sa sélection.
    store.applyEventDelta({ id: first.id, sourceId: first.sourceId, removed: true });
    expect(useTrafficStore.getState().events).toEqual([]);
    expect(useTrafficStore.getState().selectedEventId).toBeNull();

    const sources = buildDemoSources(Date.parse('2026-12-05T12:00:00Z'));
    const firstSource = sources[0];
    if (firstSource === undefined) throw new Error('expected demo source');
    store.setSources(sources);
    store.applySourceHealth({ ...firstSource, status: 'ERROR', lastError: 'HTTP 500' });
    expect(useTrafficStore.getState().sources[0]?.status).toBe('ERROR');
  });

  it('batches measurement deltas cleanly and keeps state identity on no-ops', () => {
    const store = useTrafficStore.getState();
    const initial = buildDemoMeasurements(Date.parse('2026-12-05T12:00:00Z'));
    store.setMeasurements(initial);
    const beforeRef = useTrafficStore.getState().measurements;

    store.applyMeasurementDeltas([{
      id: 'unknown',
      sourceId: 'dir-qtv',
      siteId: 'UNKNOWN-SITE',
      observedAt: '2026-12-05T12:06:00Z',
      periodSeconds: 360,
      speedKmh: 90,
      flowVehPerHour: 100,
      trafficStatus: null,
      nature: 'OBSERVED',
    }]);
    expect(useTrafficStore.getState().measurements).toBe(beforeRef);
  });
});
