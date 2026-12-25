import { formatCount } from '../ui/format';
import type { TrafficFreshness, TrafficSourceStatus } from './trafficTypes';

export type SpeedBucket = 'free' | 'slow' | 'congested' | 'stale' | 'unknown';
export type TrafficEventCategory = 'accident' | 'congestion' | 'works' | 'closure' | 'weather' | 'other';

const FRESHNESS_LABELS: Record<TrafficFreshness, string> = {
  REALTIME: 'Temps réel',
  RECENT: 'Récent',
  DEGRADED: 'Dégradé',
  STALE: 'Périmé',
};

export function freshnessLabel(freshness: TrafficFreshness): string {
  return FRESHNESS_LABELS[freshness];
}

const SOURCE_STATUS_LABELS: Record<TrafficSourceStatus, string> = {
  ACTIVE: 'Active',
  STALE: 'Périmée',
  ERROR: 'En erreur',
  SUSPENDED: 'Suspendue',
  DISABLED: 'Désactivée',
  UNAVAILABLE: 'Non accessible (identifiants absents)',
};

export function sourceStatusLabel(status: TrafficSourceStatus): string {
  return SOURCE_STATUS_LABELS[status];
}

const EVENT_TYPE_LABELS: Readonly<Record<string, string>> = {
  ACCIDENT: 'Accident',
  ABNORMAL_TRAFFIC: 'Bouchon / trafic dense',
  MAINTENANCE_WORKS: 'Chantier / entretien',
  CONSTRUCTION_WORKS: 'Travaux',
  ROAD_OR_CARRIAGEWAY_OR_LANE_MANAGEMENT: 'Gestion de voie / chaussée',
  REROUTING_MANAGEMENT: 'Déviation',
  GENERAL_NETWORK_MANAGEMENT: 'Mesure d’exploitation',
  SPEED_MANAGEMENT: 'Limitation temporaire',
  VEHICLE_OBSTRUCTION: 'Véhicule arrêté / obstacle',
  GENERAL_OBSTRUCTION: 'Obstacle sur la chaussée',
  ANIMAL_PRESENCE_OBSTRUCTION: 'Animal sur la chaussée',
  ENVIRONMENTAL_OBSTRUCTION: 'Obstacle naturel',
  INFRASTRUCTURE_DAMAGE_OBSTRUCTION: 'Dommage d’infrastructure',
  WEATHER_RELATED_ROAD_CONDITIONS: 'Conditions météo',
  NON_WEATHER_RELATED_ROAD_CONDITIONS: 'État de chaussée dégradé',
  ROADSIDE_SERVICE_DISRUPTION: 'Perturbation d’aire de service',
  GENERAL_INSTRUCTION_OR_MESSAGE_TO_ROAD_USERS: 'Message aux usagers',
  OTHER: 'Événement routier',
};

/** Le collecteur publie les noms de classes DATEX II (« MaintenanceWorks ») ; les libellés sont indexés en MAINTENANCE_WORKS. */
const eventTypeKey = (type: string): string => type.replace(/([a-z])([A-Z])/g, '$1_$2').toUpperCase();

export function eventTypeLabel(type: string): string {
  return EVENT_TYPE_LABELS[eventTypeKey(type)] ?? 'Événement routier';
}

export function eventCategory(datexType: string): TrafficEventCategory {
  const type = eventTypeKey(datexType);
  if (type === 'ACCIDENT') return 'accident';
  if (type === 'ABNORMAL_TRAFFIC') return 'congestion';
  if (type === 'MAINTENANCE_WORKS' || type === 'CONSTRUCTION_WORKS') return 'works';
  if (type === 'REROUTING_MANAGEMENT' || type === 'ROAD_OR_CARRIAGEWAY_OR_LANE_MANAGEMENT' || type === 'GENERAL_NETWORK_MANAGEMENT') {
    return 'closure';
  }
  if (type === 'WEATHER_RELATED_ROAD_CONDITIONS' || type === 'NON_WEATHER_RELATED_ROAD_CONDITIONS') return 'weather';
  return 'other';
}

export function severityLabel(severity: string | null): string {
  switch (severity?.toLowerCase()) {
    case 'highest':
    case 'high':
      return 'Élevée';
    case 'medium':
      return 'Moyenne';
    case 'low':
    case 'lowest':
      return 'Faible';
    default:
      return 'Non précisée';
  }
}

/** Une valeur absente reste « – » et n'est jamais convertie en 0 km/h. */
export function formatSpeed(kmh: number | null): string {
  return kmh === null ? '–' : `${Math.round(kmh)} km/h`;
}

/** Un débit absent reste « – » ; 0 véh./h n'est affiché que lorsque la valeur 0 est réellement mesurée. */
export function formatFlow(vehPerHour: number | null): string {
  return vehPerHour === null ? '–' : `${formatCount(Math.round(vehPerHour))} véh./h`;
}

const TRAFFIC_STATUS_LABELS: Readonly<Record<string, string>> = {
  freeflow: 'Fluide',
  heavy: 'Dense',
  congested: 'Bouchonné',
  impossible: 'Bloqué',
  unknown: 'Inconnu',
};

export function trafficStatusLabel(status: string | null): string {
  if (status === null || status === '') return '–';
  return TRAFFIC_STATUS_LABELS[status.toLowerCase()] ?? status;
}

/** Une mesure périmée bascule toujours dans la catégorie visuelle « stale », jamais comme temps réel. */
export function speedBucket(
  speedKmh: number | null,
  freshness: TrafficFreshness,
  trafficStatus: string | null = null,
): SpeedBucket {
  if (freshness === 'STALE') return 'stale';
  if (speedKmh !== null) {
    if (speedKmh < 50) return 'congested';
    if (speedKmh < 85) return 'slow';
    return 'free';
  }
  switch (trafficStatus?.toLowerCase()) {
    case 'freeflow':
      return 'free';
    case 'heavy':
      return 'slow';
    case 'congested':
    case 'impossible':
      return 'congested';
    default:
      return 'unknown';
  }
}
