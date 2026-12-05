import { create } from 'zustand';
import type {
  SegmentTraffic,
  TrafficCoverage,
  TrafficEvent,
  TrafficEventDelta,
  TrafficMeasurement,
  TrafficMeasurementDelta,
  TrafficSource,
} from './trafficTypes';

export interface TrafficState {
  readonly measuredLayer: boolean;
  readonly eventsLayer: boolean;
  readonly sourcesOpen: boolean;
  readonly measurements: readonly TrafficMeasurement[];
  readonly events: readonly TrafficEvent[];
  readonly sources: readonly TrafficSource[];
  readonly coverage: TrafficCoverage | null;
  readonly selectedSegmentId: string | null;
  readonly selectedSiteId: string | null;
  readonly selectedSegment: SegmentTraffic | null;
  readonly selectedEventId: string | null;
  readonly error: string | null;
  readonly toggleMeasuredLayer: () => void;
  readonly toggleEventsLayer: () => void;
  readonly setSourcesOpen: (open: boolean) => void;
  readonly toggleSourcesOpen: () => void;
  readonly setMeasurements: (measurements: readonly TrafficMeasurement[]) => void;
  readonly setEvents: (events: readonly TrafficEvent[]) => void;
  readonly setSources: (sources: readonly TrafficSource[]) => void;
  readonly setCoverage: (coverage: TrafficCoverage | null) => void;
  readonly setError: (error: string | null) => void;
  readonly selectSegment: (segmentId: string | null, siteId?: string | null) => void;
  readonly setSelectedSegment: (detail: SegmentTraffic | null) => void;
  readonly selectEvent: (eventId: string | null) => void;
  readonly clearSelection: () => void;
  readonly applyMeasurementDelta: (delta: TrafficMeasurementDelta) => void;
  readonly applyMeasurementDeltas: (deltas: readonly TrafficMeasurementDelta[]) => void;
  readonly applyEventDelta: (delta: TrafficEventDelta) => void;
  readonly applyEventDeltas: (deltas: readonly TrafficEventDelta[]) => void;
  readonly applySourceHealth: (source: TrafficSource) => void;
}

export const useTrafficStore = create<TrafficState>()((set) => ({
  measuredLayer: false,
  eventsLayer: false,
  sourcesOpen: false,
  measurements: [],
  events: [],
  sources: [],
  coverage: null,
  selectedSegmentId: null,
  selectedSiteId: null,
  selectedSegment: null,
  selectedEventId: null,
  error: null,
  toggleMeasuredLayer: () => { set((s) => ({ measuredLayer: !s.measuredLayer })); },
  toggleEventsLayer: () => { set((s) => ({ eventsLayer: !s.eventsLayer })); },
  setSourcesOpen: (sourcesOpen) => { set(sourcesOpen ? { sourcesOpen, selectedSegmentId: null, selectedSiteId: null, selectedSegment: null, selectedEventId: null } : { sourcesOpen }); },
  toggleSourcesOpen: () => { set((s) => (s.sourcesOpen ? { sourcesOpen: false } : { sourcesOpen: true, selectedSegmentId: null, selectedSiteId: null, selectedSegment: null, selectedEventId: null })); },
  setMeasurements: (measurements) => { set({ measurements, error: null }); },
  setEvents: (events) => { set({ events, error: null }); },
  setSources: (sources) => { set({ sources, error: null }); },
  setCoverage: (coverage) => { set({ coverage }); },
  setError: (error) => { set({ error }); },
  selectSegment: (selectedSegmentId, selectedSiteId = null) => {
    set({
      selectedSegmentId,
      selectedSiteId,
      selectedSegment: null,
      selectedEventId: null,
      ...(selectedSegmentId !== null || selectedSiteId !== null ? { sourcesOpen: false } : {}),
    });
  },
  setSelectedSegment: (selectedSegment) => { set({ selectedSegment }); },
  selectEvent: (selectedEventId) => {
    set({
      selectedEventId,
      selectedSegmentId: null,
      selectedSiteId: null,
      selectedSegment: null,
      ...(selectedEventId !== null ? { sourcesOpen: false } : {}),
    });
  },
  clearSelection: () => {
    set({ selectedSegmentId: null, selectedSiteId: null, selectedSegment: null, selectedEventId: null });
  },
  applyMeasurementDelta: (delta) => {
    useTrafficStore.getState().applyMeasurementDeltas([delta]);
  },
  applyMeasurementDeltas: (deltas) => {
    if (deltas.length === 0) {
      return;
    }
    set((s) => {
      if (s.measurements.length === 0) {
        return s;
      }
      const byKey = new Map<string, number>();
      s.measurements.forEach((m, index) => {
        byKey.set(`${m.sourceId}\0${m.siteId}`, index);
      });
      let next: TrafficMeasurement[] | null = null;
      for (const delta of deltas) {
        const idx = byKey.get(`${delta.sourceId}\0${delta.siteId}`);
        if (idx === undefined) {
          continue;
        }
        const current = (next ?? s.measurements)[idx];
        if (current === undefined || delta.observedAt < current.observedAt) {
          continue;
        }
        next ??= [...s.measurements];
        next[idx] = {
          ...current,
          id: delta.id,
          observedAt: delta.observedAt,
          periodSeconds: delta.periodSeconds,
          speedKmh: delta.speedKmh,
          flowVehPerHour: delta.flowVehPerHour,
          trafficStatus: delta.trafficStatus,
          nature: delta.nature,
          freshness: 'REALTIME',
        };
      }
      return next === null ? s : { measurements: next };
    });
  },
  applyEventDelta: (delta) => {
    useTrafficStore.getState().applyEventDeltas([delta]);
  },
  applyEventDeltas: (deltas) => {
    if (deltas.length === 0) {
      return;
    }
    set((s) => {
      const byId = new Map<string, TrafficEvent>();
      for (const e of s.events) {
        byId.set(e.id, e);
      }
      let changed = false;
      let clearSelection = false;
      for (const delta of deltas) {
        if (delta.removed === true || delta.event === undefined) {
          if (byId.delete(delta.id)) {
            changed = true;
          }
          if (s.selectedEventId === delta.id) {
            clearSelection = true;
          }
          continue;
        }
        const incoming = delta.event;
        const existing = byId.get(incoming.id);
        if (existing !== undefined && incoming.version < existing.version) {
          continue;
        }
        byId.set(incoming.id, incoming);
        changed = true;
      }
      if (!changed && !clearSelection) {
        return s;
      }
      return {
        ...(changed ? { events: [...byId.values()] } : {}),
        ...(clearSelection ? { selectedEventId: null } : {}),
      };
    });
  },
  applySourceHealth: (source) => {
    set((s) => {
      const idx = s.sources.findIndex((existing) => existing.id === source.id);
      if (idx === -1) {
        return { sources: [...s.sources, source].sort((a, b) => a.id.localeCompare(b.id)) };
      }
      const next = [...s.sources];
      next[idx] = source;
      return { sources: next };
    });
  },
}));
