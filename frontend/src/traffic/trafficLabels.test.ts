import { describe, expect, it } from 'vitest';
import {
  eventCategory,
  eventTypeLabel,
  formatFlow,
  formatSpeed,
  freshnessLabel,
  severityLabel,
  sourceStatusLabel,
  speedBucket,
} from './trafficLabels';

describe('trafficLabels', () => {
  it('never turns missing speed or flow values into zeros', () => {
    expect(formatSpeed(null)).toBe('–');
    expect(formatSpeed(0)).toBe('0 km/h');
    expect(formatSpeed(89.6)).toBe('90 km/h');

    expect(formatFlow(null)).toBe('–');
    expect(formatFlow(0)).toBe('0 véh./h');
    expect(formatFlow(1420)).toContain('420');
  });

  it('never classifies stale measurements as realtime or free-flow', () => {
    expect(freshnessLabel('REALTIME')).toBe('Temps réel');
    expect(freshnessLabel('STALE')).toBe('Périmé');
    expect(speedBucket(110, 'STALE')).toBe('stale');
    expect(speedBucket(null, 'REALTIME')).toBe('unknown');
    expect(speedBucket(40, 'REALTIME')).toBe('congested');
    expect(speedBucket(70, 'RECENT')).toBe('slow');
    expect(speedBucket(105, 'REALTIME')).toBe('free');
  });

  it('translates event types, categories, severities, and source statuses', () => {
    expect(eventTypeLabel('ACCIDENT')).toBe('Accident');
    expect(eventCategory('ACCIDENT')).toBe('accident');
    expect(eventCategory('MAINTENANCE_WORKS')).toBe('works');
    expect(severityLabel('high')).toBe('Élevée');
    expect(sourceStatusLabel('UNAVAILABLE')).toContain('identifiants absents');
  });
});
