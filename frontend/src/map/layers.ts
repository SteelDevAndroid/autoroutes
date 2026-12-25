import type { FeatureCollection } from 'geojson';
import type { ExpressionSpecification, HillshadeLayerSpecification, LayerSpecification, SourceSpecification } from 'maplibre-gl';
import { theme as defaultTheme } from './theme';
import type { MapAppearance, Theme } from './theme';
import { FLOW_DASH_LENGTH, FLOW_REGIONAL_ZOOM, FLOW_MARK_WIDTH, FLOW_MOTION_BANDS, motionMinZoom } from '../animation/flowMotion';

export const SOURCE = {
  stations: 'stations',
  od: 'od',
  motorways: 'motorways',
  trafficMeasurements: 'traffic-measurements',
  trafficEvents: 'traffic-events',
} as const;
export const MOTORWAYS_SOURCE_LAYER = 'motorways';
export const LABEL_FONT = ['Noto Sans Regular'];

const empty = (): FeatureCollection => ({ type: 'FeatureCollection', features: [] });

export function businessSources(motorwaysUrl: string | null): Record<string, SourceSpecification> {
  const sources: Record<string, SourceSpecification> = {
    [SOURCE.stations]: { type: 'geojson', data: empty() },
    // lineMetrics : nécessaire au dégradé qui indique le sens origine → destination.
    [SOURCE.od]: { type: 'geojson', data: empty(), lineMetrics: true },
    [SOURCE.trafficMeasurements]: { type: 'geojson', data: empty() },
    [SOURCE.trafficEvents]: { type: 'geojson', data: empty() },
  };
  if (motorwaysUrl !== null) {
    sources[SOURCE.motorways] = {
      type: 'vector',
      url: motorwaysUrl,
      promoteId: { [MOTORWAYS_SOURCE_LAYER]: 'segmentId' },
      attribution: '© OpenStreetMap contributors (ODbL)',
    };
  }
  return sources;
}

/** Rayon de base (feature-state `r`, en px à z8) modulé par le zoom ; `zoom` doit rester l'entrée de l'interpolation de premier niveau. */
const stationRadius = (extra: unknown = 0): unknown => [
  'interpolate', ['linear'], ['zoom'],
  4, ['+', ['*', ['coalesce', ['feature-state', 'r'], 2.5], 0.35], extra],
  6, ['+', ['*', ['coalesce', ['feature-state', 'r'], 2.5], 0.55], extra],
  8, ['+', ['coalesce', ['feature-state', 'r'], 2.5], extra],
  13, ['+', ['*', ['coalesce', ['feature-state', 'r'], 2.5], 1.6], extra],
];

/** Expressions MapLibre qui dépendent de la palette : réappliquées à chaud par `MapController.setPalette`. */
export const stationColor = (theme: Theme): unknown => [
  'case',
  ['boolean', ['feature-state', 'stale'], false], theme.stationStale,
  ['==', ['get', 'kind'], 'PLEINE_VOIE'], theme.stationPleineVoie,
  theme.stationEchangeur,
];

export const anomalyColor = (theme: Theme): unknown => [
  'match', ['coalesce', ['feature-state', 'anomalySeverity'], 0],
  1, theme.anomalyLow, 2, theme.anomalyMedium, 3, theme.anomalyHigh, 4, theme.anomalyCritical, theme.stationStroke,
];

export const segmentColor = (theme: Theme): unknown => [
  'interpolate', ['linear'], ['coalesce', ['feature-state', 'load'], 0],
  0, theme.segmentRamp[0], 0.25, theme.segmentRamp[1], 0.5, theme.segmentRamp[2],
  0.75, theme.segmentRamp[3], 1, theme.segmentRamp[4],
];

export const measuredTrafficColor = (theme: Theme, input: unknown): unknown => [
  'match', input,
  'free', theme.trafficFree,
  'slow', theme.trafficSlow,
  'congested', theme.trafficCongested,
  'stale', theme.trafficStale,
  theme.stationStale,
];

export const flowGradient = (theme: Theme): unknown =>
  ['interpolate', ['linear'], ['line-progress'], 0, theme.odOrigin, 1, theme.odFlow];

// Le zoom reste l’entrée directe de l’interpolation, aussi pour le renfort de contour en relief.
const width = (factor = 1): ExpressionSpecification =>
  ['interpolate', ['exponential', 1.5], ['zoom'], 4, 0.6 * factor, 8, 1.6 * factor, 12, 4 * factor, 15, 10 * factor];

export const motorwayCasingWidth = (relief: boolean): ExpressionSpecification => width(relief ? 2.25 : 1.9);

export function reliefPaint(appearance: MapAppearance): NonNullable<HillshadeLayerSpecification['paint']> {
  return {
    'hillshade-exaggeration': 0.16,
    'hillshade-illumination-anchor': 'map',
    'hillshade-shadow-color': appearance === 'light' ? '#5b6e81' : '#0e151e',
    'hillshade-highlight-color': appearance === 'light' ? '#f5f9fd' : '#677786',
    'hillshade-accent-color': appearance === 'light' ? '#8a9eaa' : '#263747',
  };
}

export function motorwayLayers(theme: Theme = defaultTheme): LayerSpecification[] {
  const selectedWidth = (factor = 1): unknown => ['interpolate', ['linear'], ['zoom'], 4, 3 * factor, 8, 4 * factor, 12, 6 * factor, 15, 11 * factor];
  return [
    {
      id: 'motorways-casing',
      type: 'line',
      source: SOURCE.motorways,
      'source-layer': MOTORWAYS_SOURCE_LAYER,
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': theme.motorwayCasing, 'line-width': motorwayCasingWidth(false) },
    },
    {
      id: 'motorways',
      type: 'line',
      source: SOURCE.motorways,
      'source-layer': MOTORWAYS_SOURCE_LAYER,
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: {
        'line-color': ['case', ['get', 'concede'], theme.motorway, theme.motorwayNonConcede],
        'line-width': width(),
        'line-opacity': ['case', ['boolean', ['get', 'link'], false], 0.42, 1],
      },
    },
    {
      id: 'motorways-selected-casing',
      type: 'line',
      source: SOURCE.motorways,
      'source-layer': MOTORWAYS_SOURCE_LAYER,
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': theme.background, 'line-width': selectedWidth(1.9),
        'line-opacity': ['case', ['boolean', ['feature-state', 'axisSelected'], false], 1, 0] },
    },
    {
      id: 'motorways-selected',
      type: 'line',
      source: SOURCE.motorways,
      'source-layer': MOTORWAYS_SOURCE_LAYER,
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': theme.selection, 'line-width': selectedWidth(),
        'line-opacity': ['case', ['boolean', ['feature-state', 'axisSelected'], false], 1, 0] },
    },
    {
      id: 'motorways-concession-casing',
      type: 'line',
      source: SOURCE.motorways,
      'source-layer': MOTORWAYS_SOURCE_LAYER,
      filter: ['==', ['get', 'concession'], '__none__'],
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': theme.background, 'line-width': selectedWidth(1.9) },
    },
    {
      // Couche indépendante de la sélection d'axe et des charges : respecte les limites de concession par tronçon.
      id: 'motorways-concession',
      type: 'line',
      source: SOURCE.motorways,
      'source-layer': MOTORWAYS_SOURCE_LAYER,
      filter: ['==', ['get', 'concession'], '__none__'],
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: {
        'line-color': theme.selection,
        'line-width': selectedWidth(1.22),
        'line-opacity': 0.95,
      },
    },
    {
      id: 'segments-load',
      type: 'line',
      source: SOURCE.motorways,
      'source-layer': MOTORWAYS_SOURCE_LAYER,
      layout: { 'line-join': 'round', visibility: 'none' },
      paint: {
        'line-color': segmentColor(theme),
        'line-width': width(1.4),
        'line-opacity': ['case', ['>', ['coalesce', ['feature-state', 'load'], 0], 0], 0.95, 0],
        // Tirets = estimation : la charge des tronçons n'est jamais présentée comme mesurée.
        'line-dasharray': [2, 1.2],
      },
    },
    {
      id: 'segments-measured',
      type: 'line',
      source: SOURCE.motorways,
      'source-layer': MOTORWAYS_SOURCE_LAYER,
      layout: { 'line-join': 'round', 'line-cap': 'round', visibility: 'none' },
      paint: {
        'line-color': measuredTrafficColor(theme, ['coalesce', ['feature-state', 'measuredBucket'], 'none']),
        'line-width': width(1.55),
        'line-opacity': [
          'case',
          ['==', ['coalesce', ['feature-state', 'measuredBucket'], 'none'], 'none'], 0,
          ['==', ['feature-state', 'measuredBucket'], 'stale'], 0.45,
          0.95,
        ],
      },
    },
    {
      id: 'motorways-ref',
      type: 'symbol',
      source: SOURCE.motorways,
      'source-layer': MOTORWAYS_SOURCE_LAYER,
      minzoom: 6,
      layout: {
        'symbol-placement': 'line',
        'symbol-spacing': 400,
        'text-field': ['get', 'ref'],
        'text-font': LABEL_FONT,
        'text-size': 11,
        'text-rotation-alignment': 'viewport',
        'text-pitch-alignment': 'viewport',
      },
      paint: { 'text-color': theme.label, 'text-halo-color': theme.labelHalo, 'text-halo-width': 1.5 },
    },
  ] as LayerSpecification[];
}

export function businessLayers(theme: Theme = defaultTheme): LayerSpecification[] {
  const stationOpacity: unknown = ['case', ['boolean', ['feature-state', 'selected'], false], 1,
    ['boolean', ['feature-state', 'selectionDim'], false], 0.18, ['boolean', ['feature-state', 'dim'], false], 0.15,
    ['boolean', ['feature-state', 'stale'], false], 0.5, 0.9];
  const flowWidth: unknown = ['+', ['get', 'width'], ['case', ['boolean', ['feature-state', 'active'], false], 3, 0]];
  const flowOpacity: unknown = ['*', ['case', ['boolean', ['feature-state', 'dim'], false], 0.08, ['boolean', ['feature-state', 'active'], false], 1, ['boolean', ['feature-state', 'context'], false], 0.85, 0.4], ['case', ['==', ['get', 'density'], 0], 0.6, 1], ['coalesce', ['feature-state', 'fade'], 1]];
  return [
    {
      id: 'od-flows',
      type: 'line',
      source: SOURCE.od,
      layout: { 'line-cap': 'round', visibility: 'none' },
      paint: {
        // Flux ciblé dans la liste : plus épais ; les autres s'estompent (états posés par MapController.setHighlightedFlow).
        'line-width': ['interpolate', ['linear'], ['zoom'], 4, ['*', flowWidth, 0.5], 6, ['*', flowWidth, 0.75], 8, flowWidth],
        // `fade` : apparition et disparition en fondu (états posés par MapController, voir animation/presence.ts).
        'line-opacity': ['interpolate', ['linear'], ['zoom'], 4, ['*', flowOpacity, 0.4], 6, ['*', flowOpacity, 0.7], 8, flowOpacity],
        'line-gradient': flowGradient(theme),
      },
    },
    ...FLOW_MOTION_BANDS.map(({ id, density, gap }) => ({
      // Points clairs qui avancent dans le sens origine → destination (motif changé à chaque pas, voir animation/dash.ts).
      // line-dasharray est incompatible avec line-gradient : c'est une couche à part, au-dessus des arcs.
      id,
      minzoom: motionMinZoom(density),
      type: 'line' as const,
      source: SOURCE.od,
      filter: ['==', ['get', 'density'], density],
      layout: { 'line-cap': 'butt', visibility: 'none' },
      paint: {
        'line-color': theme.flowMark,
        'line-width': FLOW_MARK_WIDTH,
        'line-opacity': ['*', 0.85, ['case', ['boolean', ['feature-state', 'dim'], false], 0.2, 1], ['coalesce', ['feature-state', 'fade'], 1]],
        'line-dasharray': [FLOW_DASH_LENGTH, gap],
      },
    })),
    {
      id: 'stations-halo',
      type: 'circle',
      source: SOURCE.stations,
      paint: {
        'circle-radius': stationRadius(['*', ['-', 1, ['coalesce', ['feature-state', 'halo'], 0]], 14]),
        'circle-color': 'rgba(0,0,0,0)',
        'circle-stroke-color': theme.halo,
        'circle-stroke-width': 1.5,
        // Halos discrets à l'échelle nationale (densité), pleinement visibles à l'échelle régionale.
        'circle-stroke-opacity': [
          'interpolate', ['linear'], ['zoom'],
          5.5, 0,
          8, ['*', ['coalesce', ['feature-state', 'halo'], 0], 0.8],
        ],
      },
    },
    {
      id: 'stations',
      type: 'circle',
      source: SOURCE.stations,
      paint: {
        'circle-radius': stationRadius(),
        'circle-color': stationColor(theme),
        // Axe mis en évidence : les gares des autres axes s'estompent (états posés par MapController.setActiveAxis).
        'circle-opacity': ['interpolate', ['linear'], ['zoom'], 4, ['*', stationOpacity, 0.3],
          FLOW_REGIONAL_ZOOM, ['*', stationOpacity, 0.7], 8, stationOpacity],
        'circle-stroke-color': theme.stationStroke,
        'circle-stroke-opacity': ['interpolate', ['linear'], ['zoom'], 4, ['*', stationOpacity, 0.2],
          FLOW_REGIONAL_ZOOM, ['*', stationOpacity, 0.65], 8, stationOpacity],
        // Indice de forme en plus de la couleur : contour épais pour les barrières pleine voie.
        'circle-stroke-width': ['case', ['==', ['get', 'kind'], 'PLEINE_VOIE'], 2, 0.75],
      },
    },
    {
      id: 'stations-anomalies',
      type: 'circle',
      source: SOURCE.stations,
      paint: {
        'circle-radius': stationRadius(7),
        'circle-color': 'rgba(0,0,0,0)',
        'circle-stroke-color': anomalyColor(theme),
        'circle-stroke-width': ['case', ['>=', ['coalesce', ['feature-state', 'anomalySeverity'], 0], 3], 3, 2],
        'circle-stroke-opacity': ['case', ['boolean', ['feature-state', 'hasAnomalies'], false], 1, 0],
      },
    },
    {
      id: 'stations-axis',
      type: 'circle',
      source: SOURCE.stations,
      paint: {
        'circle-radius': stationRadius(3),
        'circle-color': 'rgba(0,0,0,0)',
        'circle-stroke-color': theme.odFlow,
        'circle-stroke-width': 2,
        'circle-stroke-opacity': ['case', ['boolean', ['feature-state', 'axis'], false], 1, 0],
      },
    },
    {
      id: 'stations-selected-casing',
      type: 'circle',
      source: SOURCE.stations,
      paint: {
        'circle-radius': stationRadius(10),
        'circle-color': 'rgba(0,0,0,0)',
        'circle-stroke-color': theme.background,
        'circle-stroke-width': 7,
        'circle-stroke-opacity': ['case', ['boolean', ['feature-state', 'selected'], false], 1, 0],
      },
    },
    {
      id: 'stations-selected',
      type: 'circle',
      source: SOURCE.stations,
      paint: {
        'circle-radius': stationRadius(10),
        'circle-color': 'rgba(0,0,0,0)',
        'circle-stroke-color': theme.selection,
        'circle-stroke-width': 3,
        'circle-stroke-opacity': ['case', ['boolean', ['feature-state', 'selected'], false], 1, 0],
      },
    },
    {
      id: 'traffic-measurements',
      type: 'circle',
      source: SOURCE.trafficMeasurements,
      layout: { visibility: 'none' },
      paint: {
        'circle-radius': ['interpolate', ['linear'], ['zoom'], 4, 4, 8, 6.5, 13, 10],
        'circle-color': measuredTrafficColor(theme, ['get', 'bucket']),
        'circle-opacity': ['case', ['==', ['get', 'bucket'], 'stale'], 0.55, 0.95],
        'circle-stroke-color': theme.stationStroke,
        'circle-stroke-width': ['case', ['==', ['get', 'bucket'], 'stale'], 1, 2],
      },
    },
    {
      id: 'traffic-events-ring',
      type: 'circle',
      source: SOURCE.trafficEvents,
      layout: { visibility: 'none' },
      paint: {
        'circle-radius': ['interpolate', ['linear'], ['zoom'], 4, 7, 8, 10, 13, 14],
        'circle-color': 'rgba(0,0,0,0)',
        'circle-stroke-color': [
          'match', ['get', 'severity'],
          'high', theme.trafficEventHigh,
          'medium', theme.trafficEventMedium,
          theme.trafficEventLow,
        ],
        'circle-stroke-width': 2,
        'circle-stroke-opacity': ['case', ['==', ['get', 'phase'], 'planned'], 0.5, 0.85],
      },
    },
    {
      id: 'traffic-events',
      type: 'circle',
      source: SOURCE.trafficEvents,
      layout: { visibility: 'none' },
      paint: {
        'circle-radius': ['interpolate', ['linear'], ['zoom'], 4, 4, 8, 6, 13, 8.5],
        'circle-color': [
          'match', ['get', 'severity'],
          'high', theme.trafficEventHigh,
          'medium', theme.trafficEventMedium,
          theme.trafficEventLow,
        ],
        'circle-opacity': ['case', ['==', ['get', 'phase'], 'planned'], 0.3, 1],
        'circle-stroke-color': theme.background,
        'circle-stroke-width': 1.5,
      },
    },
    {
      id: 'stations-label',
      type: 'symbol',
      source: SOURCE.stations,
      minzoom: FLOW_REGIONAL_ZOOM,
      layout: {
        'text-field': ['step', ['zoom'],
          ['case', ['==', ['get', 'kind'], 'PLEINE_VOIE'], ['get', 'name'], ''], 9, ['get', 'name']],
        'text-font': LABEL_FONT,
        'text-size': ['interpolate', ['linear'], ['zoom'], 8, 10, 13, 13],
        'text-offset': [0, 1.2],
        'text-anchor': 'top',
        'text-optional': true,
        'text-rotation-alignment': 'viewport',
        'text-pitch-alignment': 'viewport',
      },
      paint: { 'text-color': theme.label, 'text-halo-color': theme.labelHalo, 'text-halo-width': 1.5,
        'text-opacity': ['case', ['boolean', ['feature-state', 'selectionDim'], false], 0.25,
          ['boolean', ['feature-state', 'dim'], false], 0.35, 1] },
    },
  ] as LayerSpecification[];
}
