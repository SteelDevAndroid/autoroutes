import { useEffect, useRef } from 'react';
import { config } from '../config';
import { sourceStatusLabel } from '../traffic/trafficLabels';
import { useTrafficStore } from '../traffic/trafficStore';
import type { NetworkCoverage, TrafficSource } from '../traffic/trafficTypes';
import { formatCount, formatPercent, formatTime } from './format';
import { Icon } from './Icon';
import { GlassPanel } from './Spatial';
import { COMPACT_QUERY } from './useCompact';

const CONCEDED_PLACEHOLDER: TrafficSource = {
  id: 'sca-qtv',
  provider: 'Bison Futé – SCA (accès restreint)',
  url: null,
  licence: 'Licence Action B (à établir)',
  attribution: 'Sociétés concessionnaires d’autoroutes',
  formatVersion: 'DATEX II',
  network: 'CONCEDED',
  publicationPeriodSeconds: 360,
  retentionAllowedSeconds: null,
  status: 'UNAVAILABLE',
  lastAttemptAt: null,
  lastSuccessAt: null,
  lastDataAt: null,
  lastObservedAt: null,
  lastErrorAt: null,
  lastError: null,
  consecutiveFailures: 0,
  nextAttemptAt: null,
  lastRecordCount: 0,
  lastLatencyMs: null,
};

function CoverageCard({ title, stats, note }: {
  readonly title: string;
  readonly stats: NetworkCoverage;
  readonly note: string;
}) {
  const ratio = stats.recentSegmentRatio === null ? '–' : formatPercent(stats.recentSegmentRatio);
  return (
    <div className="traffic-coverage-card">
      <div className="traffic-coverage-header">
        <strong>{title}</strong>
        <span className="traffic-coverage-ratio">{ratio}</span>
      </div>
      <p className="note">
        {formatCount(stats.coveredSegments)} tronçons récents · {formatCount(stats.sitesDisplayable)} stations rattachées
        {' '}sur {formatCount(stats.sitesTotal)}
      </p>
      <p className="note">{note}</p>
    </div>
  );
}

/** Écran d'état des sources de trafic routier et de couverture séparée concédé / non concédé. */
export function TrafficSourcesPanel() {
  const open = useTrafficStore((s) => s.sourcesOpen);
  const sources = useTrafficStore((s) => s.sources);
  const coverage = useTrafficStore((s) => s.coverage);
  const error = useTrafficStore((s) => s.error);
  const close = useRef<HTMLButtonElement>(null);
  const wasOpen = useRef(false);

  useEffect(() => {
    if (open) close.current?.focus({ preventScroll: true });
    else if (wasOpen.current) {
      document.getElementById(window.matchMedia(COMPACT_QUERY).matches ? 'drawer-toggle' : 'sources-toggle')?.focus({ preventScroll: true });
    }
    wasOpen.current = open;
  }, [open]);

  if (!open) {
    return null;
  }

  const hasConcededSource = sources.some((s) => s.network === 'CONCEDED');
  const displaySources = hasConcededSource ? sources : [...sources, CONCEDED_PLACEHOLDER];

  return (
    <GlassPanel material="thick" depth="floating" className="diagnostic traffic-sources" aria-label="Sources et couverture trafic">
      <header className="panel-heading">
        <div>
          <h2>Sources et couverture trafic</h2>
          {config.demo && <span className="tag section-tag">simulé</span>}
        </div>
        <button ref={close} type="button" className="icon-button" aria-label="Fermer les sources trafic"
          onClick={() => { useTrafficStore.getState().setSourcesOpen(false); }}>
          <Icon name="close" />
        </button>
      </header>

      {error !== null && <p className="status-warn note" role="status">{error}</p>}

      {coverage !== null && (
        <section className="traffic-coverage-grid" aria-label="Couverture du réseau routier">
          <CoverageCard
            title="Réseau non concédé (DIR)"
            stats={coverage.nonConceded}
            note="Mesures ouvertes Bison Futé – DIR."
          />
          <CoverageCard
            title="Réseau concédé (SCA)"
            stats={coverage.conceded}
            note="Les vitesses DIR ne s’extrapolent pas au réseau concédé."
          />
        </section>
      )}

      <ul className="traffic-source-list" aria-label="Sources de trafic routier">
        {displaySources.map((source) => (
          <li key={source.id} className="traffic-source-item">
            <div className="traffic-source-head">
              <strong>{source.id}</strong>
              <span className={`traffic-status-badge status-${source.status.toLowerCase()}`}>
                {sourceStatusLabel(source.status)}
              </span>
            </div>
            <p className="note">{source.provider}{source.licence !== null ? ` · ${source.licence}` : ''}</p>
            <dl className="traffic-source-meta">
              <dt>Dernière collecte</dt>
              <dd>{source.lastSuccessAt === null ? '–' : formatTime(Date.parse(source.lastSuccessAt))}</dd>
              <dt>Prochaine collecte</dt>
              <dd>{source.nextAttemptAt === null ? '–' : formatTime(Date.parse(source.nextAttemptAt))}</dd>
              <dt>Enregistrements</dt>
              <dd>{formatCount(source.lastRecordCount)}</dd>
            </dl>
            {source.lastError !== null && source.lastError !== '' && (
              <p className="note status-warn">{source.lastError}</p>
            )}
          </li>
        ))}
      </ul>
    </GlassPanel>
  );
}
