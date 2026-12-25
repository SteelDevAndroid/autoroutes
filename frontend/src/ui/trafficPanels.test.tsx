import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { buildDemoCoverage, buildDemoEvents, buildDemoMeasurements, buildDemoSources } from '../demo/demoTraffic';
import { useTrafficStore } from '../traffic/trafficStore';
import { SegmentDetail } from './SegmentDetail';
import { TrafficEventDetail } from './TrafficEventDetail';
import { TrafficSourcesPanel } from './TrafficSourcesPanel';

beforeEach(() => {
  useTrafficStore.setState(useTrafficStore.getInitialState(), true);
});
afterEach(cleanup);

describe('TrafficSourcesPanel', () => {
  it('renders separate non-conceded and conceded coverage and unavailable SCA notice', () => {
    const now = Date.parse('2026-12-05T12:00:00Z');
    useTrafficStore.setState({
      sourcesOpen: true,
      sources: buildDemoSources(now),
      coverage: buildDemoCoverage(now),
    });

    render(<TrafficSourcesPanel />);

    expect(screen.getByRole('region', { name: 'Sources et couverture trafic' })).toBeTruthy();
    expect(screen.getByText('Réseau non concédé (DIR)')).toBeTruthy();
    expect(screen.getByText('80 %')).toBeTruthy();
    expect(screen.getByText('Réseau concédé (SCA)')).toBeTruthy();
    expect(screen.getByText('0 %')).toBeTruthy();
    expect(screen.getByText(/Non accessible \(identifiants absents\)/)).toBeTruthy();
  });
});

describe('TrafficEventDetail', () => {
  it('shows a planned event as such, with the day and not only the time', () => {
    const [demo] = buildDemoEvents();
    if (demo === undefined) throw new Error('expected a demo event');
    const planned = { ...demo, records: demo.records.map((r) => ({ ...r, startedAt: '2099-01-05T20:00:00Z', expectedEndAt: '2099-01-06T04:00:00Z' })) };
    useTrafficStore.setState({ events: [planned], selectedEventId: planned.id });

    render(<TrafficEventDetail />);

    expect(screen.getByText('Prévu')).toBeTruthy();
    expect(screen.getByText(/05\/01\/2099/)).toBeTruthy();
  });
});

describe('SegmentDetail', () => {
  it('shows STALE freshness as Périmé and keeps null speeds as a dash', () => {
    const now = Date.parse('2026-12-05T12:00:00Z');
    const demo = buildDemoMeasurements(now);
    const staleMeasurement = demo.find((m) => m.freshness === 'STALE');
    const nullSpeedMeasurement = demo.find((m) => m.speedKmh === null);
    if (staleMeasurement?.segmentId == null || nullSpeedMeasurement?.segmentId == null) {
      throw new Error('expected demo measurements with segmentId');
    }

    useTrafficStore.setState({
      measurements: [staleMeasurement],
      sources: buildDemoSources(now),
      selectedSegmentId: staleMeasurement.segmentId,
      selectedSegment: {
        segmentId: staleMeasurement.segmentId,
        covered: true,
        reason: 'COVERED',
        measurements: [staleMeasurement],
      },
    });
    const { rerender } = render(<SegmentDetail />);
    expect(screen.getByText('Périmé')).toBeTruthy();
    expect(screen.queryByText('Temps réel')).toBeNull();

    useTrafficStore.setState({
      measurements: [nullSpeedMeasurement],
      selectedSegmentId: nullSpeedMeasurement.segmentId,
      selectedSegment: {
        segmentId: nullSpeedMeasurement.segmentId,
        covered: true,
        reason: 'COVERED',
        measurements: [nullSpeedMeasurement],
      },
    });
    rerender(<SegmentDetail />);
    expect(screen.getByText('–')).toBeTruthy();
    expect(screen.queryByText('0 km/h')).toBeNull();
  });

  it('shows explicit uncovered state for segments without open sensors', () => {
    useTrafficStore.setState({
      selectedSegmentId: 'w-conceded-123',
      selectedSegment: {
        segmentId: 'w-conceded-123',
        covered: false,
        reason: 'UNCOVERED',
        measurements: [],
      },
    });

    render(<SegmentDetail />);
    expect(screen.getByText('Non couvert')).toBeTruthy();
    expect(screen.getByText(/ne s’extrapolent pas au réseau concédé/)).toBeTruthy();
  });
});
