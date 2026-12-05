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
  readonly applyEventDelta: (delta: TrafficEventDelta) => void;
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
    set((s) => {
      const idx = s.measurements.findIndex((m) => m.sourceId === delta.sourceId && m.siteId === delta.siteId);
      if (idx === -1) {
        return {};
      }
      const prev = s.measurements[idx];
      if (prev === undefined || delta.observedAt < prev.observedAt) {
        return {};
      }
      const next = [...s.measurements];
      next[idx] = {
        ...prev,
        id: delta.id,
        observedAt: delta.observedAt,
        periodSeconds: delta.periodSeconds,
        speedKmh: delta.speedKmh,
        flowVehPerHour: delta.flowVehPerHour,
        trafficStatus: delta.trafficStatus,
        nature: delta.nature,
        freshness: 'REALTIME',
      };
      return { measurements: next };
    });
  },
  applyEventDelta: (delta) => {
    set((s) => {
      if (delta.removed === true || delta.event === undefined) {
        return {
          events: s.events.filter((e) => e.id !== delta.id),
          ...(s.selectedEventId === delta.id ? { selectedEventId: null } : {}),
        };
      }
      const incoming = delta.event;
      const idx = s.events.findIndex((e) => e.id === incoming.id);
      if (idx === -1) {
        return { events: [incoming, ...s.events] };
      }
      const existing = s.events[idx];
      if (existing !== undefined && incoming.version < existing.version) {
        return {};
      }
      const next = [...s.events];
      next[idx] = incoming;
      return { events: next };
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
