import { fetchWithTimeout } from '../realtime/fetchTimeout';
import type {
  SegmentTraffic,
  TrafficCoverage,
  TrafficEvent,
  TrafficHistory,
  TrafficMeasurement,
  TrafficSource,
} from './trafficTypes';

async function getJson<T>(path: string, signal?: AbortSignal): Promise<T> {
  const init: RequestInit = { credentials: 'include', ...(signal === undefined ? {} : { signal }) };
  const response = await fetchWithTimeout(path, init);
  if (!response.ok) {
    throw new Error(`Données trafic indisponibles (${response.status})`);
  }
  return (await response.json()) as T;
}

export function fetchTrafficMeasurements(signal?: AbortSignal): Promise<TrafficMeasurement[]> {
  return getJson<TrafficMeasurement[]>('/api/v1/traffic/measurements?includeLowConfidence=true', signal);
}

export function fetchSegmentTraffic(segmentId: string, signal?: AbortSignal): Promise<SegmentTraffic> {
  return getJson<SegmentTraffic>(`/api/v1/traffic/segments/${encodeURIComponent(segmentId)}`, signal);
}

export function fetchTrafficEvents(signal?: AbortSignal): Promise<TrafficEvent[]> {
  return getJson<TrafficEvent[]>('/api/v1/traffic/events', signal);
}

export function fetchTrafficSources(signal?: AbortSignal): Promise<TrafficSource[]> {
  return getJson<TrafficSource[]>('/api/v1/traffic/sources', signal);
}

export function fetchTrafficCoverage(signal?: AbortSignal): Promise<TrafficCoverage> {
  return getJson<TrafficCoverage>('/api/v1/traffic/coverage', signal);
}

export function fetchTrafficHistory(
  params: {
    readonly siteId?: string | null;
    readonly segmentId?: string | null;
    readonly from: string;
    readonly to: string;
    readonly step: 'PT6M' | 'PT1H';
  },
  signal?: AbortSignal,
): Promise<TrafficHistory> {
  const query = new URLSearchParams({ from: params.from, to: params.to, step: params.step });
  if (params.siteId !== undefined && params.siteId !== null && params.siteId !== '') {
    query.set('siteId', params.siteId);
  }
  if (params.segmentId !== undefined && params.segmentId !== null && params.segmentId !== '') {
    query.set('segmentId', params.segmentId);
  }
  return getJson<TrafficHistory>(`/api/v1/traffic/history?${query.toString()}`, signal);
}
