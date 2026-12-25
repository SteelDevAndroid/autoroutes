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
  trafficStatusLabel,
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
    // Forme réellement publiée par le collecteur (EventType).
    expect(eventTypeLabel('MaintenanceWorks')).toBe('Chantier / entretien');
    expect(eventTypeLabel('GeneralInstructionOrMessageToRoadUsers')).toBe('Message aux usagers');
    expect(eventCategory('MaintenanceWorks')).toBe('works');
    expect(eventCategory('MAINTENANCE_WORKS')).toBe('works');
    expect(severityLabel('high')).toBe('Élevée');
    expect(sourceStatusLabel('UNAVAILABLE')).toContain('identifiants absents');
  });

  it('maps Traficolor statuses cleanly while respecting stale measurements', () => {
    expect(trafficStatusLabel('freeFlow')).toBe('Fluide');
    expect(trafficStatusLabel('heavy')).toBe('Dense');
    expect(trafficStatusLabel('congested')).toBe('Bouchonné');
    expect(trafficStatusLabel('impossible')).toBe('Bloqué');
    expect(trafficStatusLabel('unknown')).toBe('Inconnu');
    expect(trafficStatusLabel(null)).toBe('–');

    expect(speedBucket(null, 'REALTIME', 'freeFlow')).toBe('free');
    expect(speedBucket(null, 'REALTIME', 'heavy')).toBe('slow');
    expect(speedBucket(null, 'REALTIME', 'congested')).toBe('congested');
    expect(speedBucket(null, 'REALTIME', 'impossible')).toBe('congested');
    expect(speedBucket(null, 'REALTIME', 'unknown')).toBe('unknown');
    expect(speedBucket(null, 'STALE', 'freeFlow')).toBe('stale');
  });
});
