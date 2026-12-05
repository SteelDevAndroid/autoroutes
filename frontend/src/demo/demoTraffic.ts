import type {
  SegmentTraffic,
  TrafficCoverage,
  TrafficEvent,
  TrafficHistory,
  TrafficMeasurement,
  TrafficSource,
} from '../traffic/trafficTypes';

/**
 * Jeu de démonstration déterministe pour la phase 4 (étape 6) : aucune requête réseau, données explicitement
 * étiquetées « SIMULATED », couverture du réseau concédé nulle et une mesure volontairement périmée.
 */
export function buildDemoMeasurements(nowMs: number = Date.now()): TrafficMeasurement[] {
  const iso = (minutesAgo: number) => new Date(nowMs - minutesAgo * 60_000).toISOString();
  return [
    {
      id: 'dir-qtv:DEMO-A7-LYON',
      sourceId: 'dir-qtv',
      siteId: 'DEMO-A7-LYON',
      operator: 'DIRCE',
      roadRef: 'A7',
      direction: 'NORD_SUD',
      latitude: 45.724,
      longitude: 4.822,
      segmentId: 'demo-seg-a7-lyon',
      concessionId: null,
      network: 'NON_CONCEDED',
      matchMethod: 'AXE_GEOMETRIE_SENS',
      matchConfidence: 0.96,
      displayable: true,
      observedAt: iso(2),
      publishedAt: iso(1),
      collectedAt: iso(1),
      periodSeconds: 360,
      freshness: 'REALTIME',
      speedKmh: 94,
      flowVehPerHour: 2_380,
      trafficStatus: null,
      nature: 'SIMULATED',
    },
    {
      id: 'dir-qtv:DEMO-A620-TLS',
      sourceId: 'dir-qtv',
      siteId: 'DEMO-A620-TLS',
      operator: 'DIRSO',
      roadRef: 'A620',
      direction: 'INTERIEUR',
      latitude: 43.588,
      longitude: 1.414,
      segmentId: 'demo-seg-a620-tls',
      concessionId: null,
      network: 'NON_CONCEDED',
      matchMethod: 'AXE_GEOMETRIE_SENS',
      matchConfidence: 0.91,
      displayable: true,
      observedAt: iso(3),
      publishedAt: iso(2),
      collectedAt: iso(2),
      periodSeconds: 360,
      freshness: 'REALTIME',
      speedKmh: 42,
      flowVehPerHour: 3_120,
      trafficStatus: null,
      nature: 'SIMULATED',
    },
    {
      id: 'dir-qtv:DEMO-A630-BDX',
      sourceId: 'dir-qtv',
      siteId: 'DEMO-A630-BDX',
      operator: 'DIRA',
      roadRef: 'A630',
      direction: 'EXTERIEUR',
      latitude: 44.872,
      longitude: -0.588,
      segmentId: 'demo-seg-a630-bdx',
      concessionId: null,
      network: 'NON_CONCEDED',
      matchMethod: 'AXE_GEOMETRIE_SENS',
      matchConfidence: 0.89,
      displayable: true,
      observedAt: iso(4),
      publishedAt: iso(3),
      collectedAt: iso(3),
      periodSeconds: 360,
      freshness: 'RECENT',
      speedKmh: 72,
      flowVehPerHour: 1_840,
      trafficStatus: null,
      nature: 'SIMULATED',
    },
    {
      id: 'dir-qtv:DEMO-A31-METZ',
      sourceId: 'dir-qtv',
      siteId: 'DEMO-A31-METZ',
      operator: 'DIRE',
      roadRef: 'A31',
      direction: 'NORD_SUD',
      latitude: 49.118,
      longitude: 6.161,
      segmentId: 'demo-seg-a31-metz',
      concessionId: null,
      network: 'NON_CONCEDED',
      matchMethod: 'AXE_GEOMETRIE_CARDINAL',
      matchConfidence: 0.78,
      displayable: true,
      observedAt: iso(2),
      publishedAt: iso(1),
      collectedAt: iso(1),
      periodSeconds: 360,
      freshness: 'REALTIME',
      speedKmh: null,
      flowVehPerHour: 640,
      trafficStatus: null,
      nature: 'SIMULATED',
    },
    {
      id: 'dir-qtv:DEMO-A50-MRS',
      sourceId: 'dir-qtv',
      siteId: 'DEMO-A50-MRS',
      operator: 'DIRMED',
      roadRef: 'A50',
      direction: 'OUEST_EST',
      latitude: 43.285,
      longitude: 5.442,
      segmentId: 'demo-seg-a50-mrs',
      concessionId: null,
      network: 'NON_CONCEDED',
      matchMethod: 'AXE_GEOMETRIE_SENS',
      matchConfidence: 0.84,
      displayable: true,
      observedAt: iso(45),
      publishedAt: iso(44),
      collectedAt: iso(44),
      periodSeconds: 360,
      freshness: 'STALE',
      speedKmh: 98,
      flowVehPerHour: 1_120,
      trafficStatus: null,
      nature: 'SIMULATED',
    },
  ];
}

export function buildDemoEvents(nowMs: number = Date.now()): TrafficEvent[] {
  const iso = (minutesAgo: number) => new Date(nowMs - minutesAgo * 60_000).toISOString();
  return [
    {
      id: 'dir-events:DEMO-SIT-1',
      sourceId: 'dir-events',
      externalId: 'DEMO-SIT-1',
      version: 2,
      severity: 'high',
      updatedAt: iso(5),
      rawRecordId: 'DEMO-SIT-1#2',
      records: [{
        externalId: 'DEMO-REC-1',
        version: 2,
        type: 'ACCIDENT',
        datexType: 'Accident',
        status: 'active',
        startedAt: iso(22),
        expectedEndAt: iso(-30),
        locationType: 'Point',
        points: [{ latitude: 45.695, longitude: 4.84 }],
        roadRef: 'A7',
        prRef: '6PR800',
        direction: 'NORD_SUD',
        descriptions: ['Accident impliquant deux véhicules, neutralisation de la voie de droite (données simulées).'],
      }],
    },
    {
      id: 'dir-events:DEMO-SIT-2',
      sourceId: 'dir-events',
      externalId: 'DEMO-SIT-2',
      version: 1,
      severity: 'medium',
      updatedAt: iso(12),
      rawRecordId: 'DEMO-SIT-2#1',
      records: [{
        externalId: 'DEMO-REC-2',
        version: 1,
        type: 'MAINTENANCE_WORKS',
        datexType: 'MaintenanceWorks',
        status: 'active',
        startedAt: iso(90),
        expectedEndAt: iso(-120),
        locationType: 'Linear',
        points: [{ latitude: 43.595, longitude: 1.445 }],
        roadRef: 'A620',
        prRef: '12PR100',
        direction: 'INTERIEUR',
        descriptions: ['Travaux de chaussée en cours, vitesse limitée à 70 km/h (données simulées).'],
      }],
    },
    {
      id: 'dir-events:DEMO-SIT-3',
      sourceId: 'dir-events',
      externalId: 'DEMO-SIT-3',
      version: 1,
      severity: 'high',
      updatedAt: iso(4),
      rawRecordId: 'DEMO-SIT-3#1',
      records: [{
        externalId: 'DEMO-REC-3',
        version: 1,
        type: 'ABNORMAL_TRAFFIC',
        datexType: 'AbnormalTraffic',
        status: 'active',
        startedAt: iso(18),
        expectedEndAt: null,
        locationType: 'Linear',
        points: [{ latitude: 44.88, longitude: -0.56 }],
        roadRef: 'A630',
        prRef: '4PR200',
        direction: 'EXTERIEUR',
        descriptions: ['Bouchon sur 4 km à l’approche de la rocade nord (données simulées).'],
      }],
    },
  ];
}

export function buildDemoSources(nowMs: number = Date.now()): TrafficSource[] {
  const iso = (minutesAgo: number) => new Date(nowMs - minutesAgo * 60_000).toISOString();
  const nextIso = (minutesAhead: number) => new Date(nowMs + minutesAhead * 60_000).toISOString();
  return [
    {
      id: 'dir-qtv',
      provider: 'Bison Futé – DIR (simulé)',
      url: 'https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/QTV-DIR/',
      licence: 'Licence Ouverte 2.0',
      attribution: 'Ministère chargé des transports — Bison Futé (DIR)',
      formatVersion: 'DATEX II 2.x',
      network: 'NON_CONCEDED',
      publicationPeriodSeconds: 360,
      retentionAllowedSeconds: null,
      status: 'ACTIVE',
      lastAttemptAt: iso(1),
      lastSuccessAt: iso(1),
      lastDataAt: iso(2),
      lastObservedAt: iso(2),
      lastErrorAt: null,
      lastError: null,
      consecutiveFailures: 0,
      nextAttemptAt: nextIso(5),
      lastRecordCount: 5,
      lastLatencyMs: 42,
    },
    {
      id: 'dir-events',
      provider: 'Bison Futé – DIR (simulé)',
      url: 'https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/Evenementiel-DIR/grt/RRN/',
      licence: 'Licence Ouverte 2.0',
      attribution: 'Ministère chargé des transports — Bison Futé (DIR)',
      formatVersion: 'DATEX II 2.x',
      network: 'NON_CONCEDED',
      publicationPeriodSeconds: 120,
      retentionAllowedSeconds: null,
      status: 'ACTIVE',
      lastAttemptAt: iso(1),
      lastSuccessAt: iso(1),
      lastDataAt: iso(4),
      lastObservedAt: iso(4),
      lastErrorAt: null,
      lastError: null,
      consecutiveFailures: 0,
      nextAttemptAt: nextIso(1),
      lastRecordCount: 3,
      lastLatencyMs: 28,
    },
  ];
}

export function buildDemoCoverage(nowMs: number = Date.now()): TrafficCoverage {
  return {
    evaluatedAt: new Date(nowMs).toISOString(),
    minConfidence: 0.7,
    graphSegments: null,
    conceded: {
      sitesTotal: 0,
      sitesMatched: 0,
      sitesDisplayable: 0,
      sitesWithRecentMeasurement: 0,
      coveredSegments: 0,
      recentSegmentRatio: 0,
    },
    nonConceded: {
      sitesTotal: 5,
      sitesMatched: 5,
      sitesDisplayable: 5,
      sitesWithRecentMeasurement: 4,
      coveredSegments: 4,
      recentSegmentRatio: 0.8,
    },
  };
}

export function demoSegmentDetail(
  measurements: readonly TrafficMeasurement[],
  segmentId: string | null,
  siteId: string | null,
): SegmentTraffic {
  const matched = measurements.filter((m) =>
    (siteId !== null && m.siteId === siteId) || (segmentId !== null && m.segmentId === segmentId),
  );
  return {
    segmentId: segmentId ?? siteId ?? 'inconnu',
    covered: matched.length > 0,
    reason: matched.length > 0 ? 'COVERED' : 'UNCOVERED',
    measurements: matched,
  };
}

export function demoTrafficHistory(
  measurement: TrafficMeasurement | undefined,
  step: 'PT6M' | 'PT1H',
  nowMs: number = Date.now(),
): TrafficHistory {
  const stepMs = step === 'PT1H' ? 3_600_000 : 360_000;
  const count = step === 'PT1H' ? 6 : 8;
  const baseSpeed = measurement?.speedKmh ?? null;
  const baseFlow = measurement?.flowVehPerHour ?? 1_200;
  const points = Array.from({ length: count }, (_, idx) => {
    const t = nowMs - (count - 1 - idx) * stepMs;
    const speedKmh = baseSpeed === null ? null : Math.max(25, Math.round(baseSpeed + ((idx % 3) - 1) * 6));
    const flowVehPerHour = Math.max(0, Math.round(baseFlow * (0.85 + (idx % 4) * 0.08)));
    return {
      bucket: new Date(t).toISOString(),
      speedKmh,
      flowVehPerHour,
      sampleCount: 1,
      freshness: measurement?.freshness === 'STALE' ? 'STALE' as const : idx === count - 1 ? 'REALTIME' as const : 'RECENT' as const,
      nature: 'SIMULATED' as const,
    };
  });
  return {
    siteId: measurement?.siteId ?? null,
    segmentId: measurement?.segmentId ?? null,
    sourceId: measurement?.sourceId ?? 'dir-qtv',
    step,
    from: points[0]?.bucket ?? new Date(nowMs - count * stepMs).toISOString(),
    to: new Date(nowMs).toISOString(),
    points,
  };
}
