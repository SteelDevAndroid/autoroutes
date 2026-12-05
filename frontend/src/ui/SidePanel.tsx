import { useState } from 'react';
import { buildAxisGroups } from '../map/axes';
import type { AxisGroup } from '../map/axes';
import { config } from '../config';
import type { StationCollection } from '../map/referentiel';
import type { StationStore } from '../state/stationStore';
import { useUiStore } from '../state/uiStore';
import type { FlowKey } from '../state/uiStore';
import { useTrafficStore } from '../traffic/trafficStore';
import { GlassSidebar, SpatialButton } from './Spatial';
import { Appearance } from './Appearance';
import { Icon } from './Icon';
import { useCompact } from './useCompact';
import { ActivityPanel } from './ActivityPanel';
import { Legend } from './Legend';
import { OdPanel } from './OdPanel';
import { ActiveFilters } from './ActiveFilters';
import { SearchBox } from './SearchBox';
import { Section } from './Section';
import { SegmentsPanel } from './SegmentsPanel';
import { AxisSummary } from './AxisSummary';

function ConcessionFocus({ code, focus }: { readonly code: string; readonly focus: (code: string) => Promise<boolean | null> }) {
  const [status, setStatus] = useState<'idle' | 'loading' | 'empty' | 'error'>('idle');
  return <div className="concession-focus">
    <button type="button" className="icon-button" disabled={status === 'loading'} onClick={() => {
      setStatus('loading');
      void focus(code).then((found) => { setStatus(found === false ? 'empty' : 'idle'); }, () => { setStatus('error'); });
    }}>Cadrer la concession</button>
    <span className="note" role="status">{status === 'loading' ? 'Lecture du réseau…' : status === 'empty'
      ? 'Aucun tracé à cadrer pour cette concession.' : status === 'error' ? 'Tracé indisponible. Réessayez.' : ''}</span>
  </div>;
}

export function SidePanel({ stations, store, onFocus, onFocusAxis, onFocusConcession, onFocusFlow, onResetView }: {
  readonly stations: StationCollection;
  readonly store: StationStore;
  readonly onFocus: (index: number) => void;
  readonly onFocusAxis: (group: AxisGroup) => void;
  readonly onFocusConcession: (code: string) => Promise<boolean | null>;
  readonly onFocusFlow: (flow: FlowKey) => void;
  readonly onResetView: () => void;
}) {
  const compact = useCompact();
  const concession = useUiStore((s) => s.concession);
  const setConcession = useUiStore((s) => s.setConcession);
  const layers = useUiStore((s) => s.layers);
  const kinds = useUiStore((s) => s.kinds);
  const toggleLayer = useUiStore((s) => s.toggleLayer);
  const toggleKind = useUiStore((s) => s.toggleKind);
  const reducedMotion = useUiStore((s) => s.reducedMotion);
  const setReducedMotion = useUiStore((s) => s.setReducedMotion);
  const palette = useUiStore((s) => s.palette);
  const setPalette = useUiStore((s) => s.setPalette);
  const diagnosticOpen = useUiStore((s) => s.diagnosticOpen);
  const toggleDiagnostic = useUiStore((s) => s.toggleDiagnostic);
  const drawerOpen = useUiStore((s) => s.drawerOpen);
  const measuredLayer = useTrafficStore((s) => s.measuredLayer);
  const eventsLayer = useTrafficStore((s) => s.eventsLayer);
  const sourcesOpen = useTrafficStore((s) => s.sourcesOpen);
  const toggleMeasuredLayer = useTrafficStore((s) => s.toggleMeasuredLayer);
  const toggleEventsLayer = useTrafficStore((s) => s.toggleEventsLayer);
  const toggleSourcesOpen = useTrafficStore((s) => s.toggleSourcesOpen);
  const segmentCapability = useUiStore((s) => s.capabilities?.segments);
  const segmentsUnavailable = !config.demo && segmentCapability !== 'READY';
  return (
    <GlassSidebar id="side-panel" className={`side${drawerOpen ? ' side-open' : ''}`} data-tour="panel"
      role={compact && drawerOpen ? 'dialog' : undefined} aria-modal={compact && drawerOpen ? true : undefined} aria-labelledby="explorer-title">
      <header className="side-heading"><div><h2 id="explorer-title">Explorer le réseau</h2></div>
        <SpatialButton type="button" className="icon-button drawer-close" aria-label="Fermer le panneau" onClick={() => { useUiStore.getState().setDrawerOpen(false); document.getElementById('drawer-toggle')?.focus(); }}><Icon name="close" /></SpatialButton>
      </header>
      <SearchBox stations={stations} onFocusStation={onFocus} onFocusAxis={onFocusAxis} />
      <div className="control-group concession-selector">
        <label htmlFor="concession-filter">Concession autoroutière</label>
        <select id="concession-filter" value={concession ?? ''} onChange={(event) => { setConcession(event.target.value || null); }}
          aria-describedby="concession-help" style={{ width: '100%', marginTop: 6 }}>
          <option value="">Toutes les concessions</option>
          {['APRR', 'AREA', 'ASF', 'ESCOTA', 'SANEF', 'SAPN', 'COFIROUTE', 'ATMB', 'SFTRF',
            'ALIS', 'ALIENOR', 'ATLANDES', 'ADELAC', 'ALBEA', 'ALICORNE',
            'ARCOUR', 'ALIAE', 'ARCOS', 'AMEDEA', 'ATOSCA'].map((code) => (
            <option key={code} value={code}>{code}</option>
          ))}
        </select>
        <p id="concession-help" className="note">Met en évidence les tronçons dont le gestionnaire est identifié dans les données cartographiques.
          Les tronçons non renseignés restent neutres.</p>
        {concession !== null && (config.motorwaysUrl === null
          ? <p className="note">Le cadrage nécessite les tuiles autoroutières.</p>
          : <ConcessionFocus key={concession} code={concession} focus={onFocusConcession} />)}
      </div>
      <div className="side-content">
      {compact && drawerOpen && <ActiveFilters stations={stations} />}
      <AxisSummary stations={stations} store={store} onFocus={onFocus}
        onFrame={(axis) => {
          const group = buildAxisGroups(stations).find((candidate) => candidate.value === axis);
          if (group !== undefined) onFocusAxis(group);
        }} />
      <Section id="layers" title="Couches et gares">
        <fieldset className="control-group"><legend>Affichage sur la carte</legend>
        <label><input type="checkbox" checked={layers.stations} onChange={() => { toggleLayer('stations'); }} /> Activité des gares</label>
        <label><input type="checkbox" checked={layers.labels} onChange={() => { toggleLayer('labels'); }} /> Noms des gares</label>
        <label><input type="checkbox" checked={layers.axes} onChange={() => { toggleLayer('axes'); }} /> Noms des autoroutes</label>
        <label><input type="checkbox" checked={layers.od} onChange={() => { toggleLayer('od'); }} /> Flux origine → destination</label>
        <label><input type="checkbox" checked={layers.segments} disabled={segmentsUnavailable} aria-describedby={segmentsUnavailable ? 'segments-availability' : undefined} onChange={() => { toggleLayer('segments'); }} /> Charge des tronçons (estimée)</label>
        <label><input type="checkbox" checked={measuredLayer} onChange={() => { toggleMeasuredLayer(); }} /> Trafic mesuré (DIR)</label>
        <label><input type="checkbox" checked={eventsLayer} onChange={() => { toggleEventsLayer(); }} /> Événements routiers (DIR)</label>
        {segmentsUnavailable && <p id="segments-availability" className="note">{segmentCapability === 'DISABLED'
          ? 'Estimation indisponible : aucun graphe routier activé.'
          : segmentCapability === 'STARTING' ? 'Le premier calcul des tronçons est en cours.'
          : 'Disponibilité des tronçons non vérifiée. Nouvelle vérification automatique.'}</p>}
        </fieldset>
        <fieldset className="control-group"><legend>Types de gares</legend>
        <label><input type="checkbox" checked={kinds.has('ECHANGEUR')} onChange={() => { toggleKind('ECHANGEUR'); }} /> Gares d’échangeur</label>
        <label><input type="checkbox" checked={kinds.has('PLEINE_VOIE')} onChange={() => { toggleKind('PLEINE_VOIE'); }} /> Barrières pleine voie</label>
        </fieldset>

      </Section>
      <ActivityPanel stations={stations} store={store} onFocus={onFocus} />
      {layers.od && <OdPanel stations={stations} onFocusFlow={onFocusFlow} />}
      {layers.segments && <SegmentsPanel />}
      <Legend />
      </div>
      <details className="preferences"><summary><Icon name="settings" /> Préférences d’affichage<Icon name="chevron" className="preferences-chevron" /></summary><div className="preferences-body">
        <label><input type="checkbox" checked={palette === 'cvd'} onChange={(e) => { setPalette(e.target.checked ? 'cvd' : 'default'); }} /> Couleurs adaptées au daltonisme</label>
        <label><input type="checkbox" checked={reducedMotion} onChange={(e) => { setReducedMotion(e.target.checked); }} /> Réduire les animations</label>
      <Appearance /></div></details>
      <section className="side-actions" aria-label="Outils de la carte">
        <SpatialButton type="button" className="icon-button" onClick={() => { onResetView(); if (compact) { useUiStore.getState().setDrawerOpen(false); document.getElementById('drawer-toggle')?.focus(); } }}><Icon name="globe" />Vue France entière</SpatialButton>{' '}
        <SpatialButton id="diagnostic-toggle" type="button" className="icon-button" onClick={() => { useTrafficStore.getState().setSourcesOpen(false); toggleDiagnostic(); if (compact) useUiStore.getState().setDrawerOpen(false); }} aria-expanded={diagnosticOpen}><Icon name="activity" />Diagnostic</SpatialButton>{' '}
        <SpatialButton id="sources-toggle" type="button" className="icon-button" onClick={() => { if (diagnosticOpen) toggleDiagnostic(); toggleSourcesOpen(); if (compact) useUiStore.getState().setDrawerOpen(false); }} aria-expanded={sourcesOpen}>Sources</SpatialButton>
      </section>
    </GlassSidebar>
  );
}
