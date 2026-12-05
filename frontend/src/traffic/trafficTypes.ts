export type TrafficFreshness = 'REALTIME' | 'RECENT' | 'DEGRADED' | 'STALE';

export type TrafficNature = 'OBSERVED' | 'SIMULATED';

export type TrafficSourceStatus = 'ACTIVE' | 'STALE' | 'ERROR' | 'SUSPENDED' | 'DISABLED' | 'UNAVAILABLE';

export interface TrafficMeasurement {
  readonly id: string;
  readonly sourceId: string;
  readonly siteId: string;
  readonly operator: string | null;
  readonly roadRef: string | null;
  readonly direction: string | null;
  readonly latitude: number | null;
  readonly longitude: number | null;
  readonly segmentId: string | null;
  readonly concessionId: string | null;
  readonly network: string;
  readonly matchMethod: string | null;
  readonly matchConfidence: number | null;
  readonly displayable: boolean;
  readonly observedAt: string;
  readonly publishedAt: string | null;
  readonly collectedAt: string;
  readonly periodSeconds: number;
  readonly freshness: TrafficFreshness;
  readonly speedKmh: number | null;
  readonly flowVehPerHour: number | null;
  readonly trafficStatus: string | null;
  readonly nature: TrafficNature;
}

export interface SegmentTraffic {
  readonly segmentId: string;
  readonly covered: boolean;
  readonly reason: string;
  readonly measurements: readonly TrafficMeasurement[];
}

export interface TrafficPosition {
  readonly latitude: number;
  readonly longitude: number;
}

export interface TrafficEventRecord {
  readonly externalId: string;
  readonly version: number;
  readonly type: string;
  readonly datexType: string | null;
  readonly status: string | null;
  readonly startedAt: string | null;
  readonly expectedEndAt: string | null;
  readonly locationType: string | null;
  readonly points: readonly TrafficPosition[] | null;
  readonly roadRef: string | null;
  readonly prRef: string | null;
  readonly direction: string | null;
  readonly descriptions: readonly string[] | null;
}

export interface TrafficEvent {
  readonly id: string;
  readonly sourceId: string;
  readonly externalId: string;
  readonly version: number;
  readonly severity: string | null;
  readonly updatedAt: string | null;
  readonly records: readonly TrafficEventRecord[];
  readonly rawRecordId: string | null;
}

export interface TrafficSource {
  readonly id: string;
  readonly provider: string;
  readonly url: string | null;
  readonly licence: string | null;
  readonly attribution: string | null;
  readonly formatVersion: string | null;
  readonly network: string;
  readonly publicationPeriodSeconds: number;
  readonly retentionAllowedSeconds: number | null;
  readonly status: TrafficSourceStatus;
  readonly lastAttemptAt: string | null;
  readonly lastSuccessAt: string | null;
  readonly lastDataAt: string | null;
  readonly lastObservedAt: string | null;
  readonly lastErrorAt: string | null;
  readonly lastError: string | null;
  readonly consecutiveFailures: number;
  readonly nextAttemptAt: string | null;
  readonly lastRecordCount: number;
  readonly lastLatencyMs: number | null;
}

export interface NetworkCoverage {
  readonly sitesTotal: number;
  readonly sitesMatched: number;
  readonly sitesDisplayable: number;
  readonly sitesWithRecentMeasurement: number;
  readonly coveredSegments: number;
  readonly recentSegmentRatio: number | null;
}

export interface TrafficCoverage {
  readonly evaluatedAt: string;
  readonly minConfidence: number;
  readonly graphSegments: number | null;
  readonly conceded: NetworkCoverage;
  readonly nonConceded: NetworkCoverage;
}

export interface TrafficHistoryPoint {
  readonly bucket: string;
  readonly speedKmh: number | null;
  readonly flowVehPerHour: number | null;
  readonly sampleCount: number;
  readonly freshness: TrafficFreshness;
  readonly nature: TrafficNature;
}

export interface TrafficHistory {
  readonly siteId: string | null;
  readonly segmentId: string | null;
  readonly sourceId: string | null;
  readonly step: 'PT6M' | 'PT1H';
  readonly from: string;
  readonly to: string;
  readonly points: readonly TrafficHistoryPoint[];
}

export interface TrafficMeasurementDelta {
  readonly id: string;
  readonly sourceId: string;
  readonly siteId: string;
  readonly observedAt: string;
  readonly periodSeconds: number;
  readonly speedKmh: number | null;
  readonly flowVehPerHour: number | null;
  readonly trafficStatus: string | null;
  readonly nature: TrafficNature;
}

export interface TrafficEventDelta {
  readonly id: string;
  readonly sourceId: string | null;
  readonly removed?: boolean;
  readonly event?: TrafficEvent;
}
