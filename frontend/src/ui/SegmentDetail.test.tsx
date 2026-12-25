import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { useTrafficStore } from '../traffic/trafficStore';
import type { TrafficMeasurement } from '../traffic/trafficTypes';
import { SegmentDetail } from './SegmentDetail';

beforeEach(() => {
  useTrafficStore.setState(useTrafficStore.getInitialState(), true);
});
afterEach(cleanup);

describe('SegmentDetail (Traficolor)', () => {
  it('shows Traficolor trafficStatus and keeps absent speed and flow as dashes', () => {
    const measurement: TrafficMeasurement = {
      id: 'dir-traficolor:MQR69.M2:2026-12-04T12:06:00Z',
      sourceId: 'dir-traficolor',
      siteId: 'MQR69.M2',
      operator: 'DIRCE',
      roadRef: 'A43',
      direction: 'OUEST_EST',
      latitude: 45.72,
      longitude: 4.91,
      segmentId: 'seg-a43-lyon',
      concessionId: null,
      network: 'NON_CONCEDED',
      matchMethod: 'AXE_GEOMETRIE_SENS',
      matchConfidence: 0.91,
      displayable: true,
      observedAt: '2026-12-04T12:06:00Z',
      publishedAt: '2026-12-04T12:09:38Z',
      collectedAt: '2026-12-04T12:10:00Z',
      periodSeconds: 60,
      freshness: 'REALTIME',
      speedKmh: null,
      flowVehPerHour: null,
      trafficStatus: 'heavy',
      nature: 'OBSERVED',
    };

    useTrafficStore.setState({
      measurements: [measurement],
      sources: [
        {
          id: 'dir-traficolor',
          provider: 'Bison Futé – DIR (Traficolor)',
          url: 'https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/TRAFICOLOR-DIR/TraficLyon/',
          licence: 'Licence Ouverte 2.0',
          attribution: 'Bison Futé – DIR, Licence Ouverte 2.0',
          formatVersion: 'DATEX II 2.x',
          network: 'NON_CONCEDED',
          publicationPeriodSeconds: 60,
          retentionAllowedSeconds: null,
          status: 'ACTIVE',
          lastAttemptAt: '2026-12-04T12:10:00Z',
          lastSuccessAt: '2026-12-04T12:10:00Z',
          lastDataAt: '2026-12-04T12:09:38Z',
          lastObservedAt: '2026-12-04T12:06:00Z',
          lastErrorAt: null,
          lastError: null,
          consecutiveFailures: 0,
          nextAttemptAt: '2026-12-04T12:11:00Z',
          lastRecordCount: 8,
          lastLatencyMs: 120,
        },
      ],
      selectedSegmentId: 'seg-a43-lyon',
      selectedSegment: {
        segmentId: 'seg-a43-lyon',
        covered: true,
        reason: 'COVERED',
        measurements: [measurement],
      },
    });

    render(<SegmentDetail />);

    expect(screen.getByText('État du trafic')).toBeTruthy();
    expect(screen.getByText('Dense')).toBeTruthy();
    expect(screen.getAllByText('–')).toHaveLength(2);
    expect(screen.queryByText('0 km/h')).toBeNull();
  });
});
