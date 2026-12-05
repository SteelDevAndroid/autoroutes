import { useEffect, useRef, useState } from 'react';
import { config } from '../config';
import { demoSegmentDetail, demoTrafficHistory } from '../demo/demoTraffic';
import { fetchSegmentTraffic, fetchTrafficHistory } from '../traffic/trafficApi';
import { formatFlow, formatSpeed, freshnessLabel, trafficStatusLabel } from '../traffic/trafficLabels';
import { useTrafficStore } from '../traffic/trafficStore';
import type { SegmentTraffic, TrafficHistory } from '../traffic/trafficTypes';
import { formatPercent, formatTime } from './format';
import { Icon } from './Icon';
import { GlassPanel } from './Spatial';
import { Sparkline } from './Sparkline';

/** Fiche de tronçon ou de point de mesure DIR : fraîcheur, rattachement, valeurs absentes « – » et état « non couvert ». */
export function SegmentDetail() {
  const segmentId = useTrafficStore((s) => s.selectedSegmentId);
  const siteId = useTrafficStore((s) => s.selectedSiteId);

  if (segmentId === null && siteId === null) {
    return null;
  }

  return <SegmentDetailContent key={segmentId ?? siteId ?? ''} segmentId={segmentId} siteId={siteId} />;
}

function SegmentDetailContent({ segmentId, siteId }: {
  readonly segmentId: string | null;
  readonly siteId: string | null;
}) {
  const storedDetail = useTrafficStore((s) => s.selectedSegment);
  const setSelectedSegment = useTrafficStore((s) => s.setSelectedSegment);
  const measurements = useTrafficStore((s) => s.measurements);
  const sources = useTrafficStore((s) => s.sources);
  const [step, setStep] = useState<'PT6M' | 'PT1H'>('PT6M');
  const [history, setHistory] = useState<TrafficHistory | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const closeButton = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    closeButton.current?.focus({ preventScroll: true });
  }, [segmentId, siteId]);

  useEffect(() => {
    if (config.demo) {
      return undefined;
    }
    const abort = new AbortController();
    const loadDetail = segmentId !== null
      ? fetchSegmentTraffic(segmentId, abort.signal)
      : Promise.resolve<SegmentTraffic>(demoSegmentDetail(useTrafficStore.getState().measurements, null, siteId));
    loadDetail.then((detail) => {
      if (abort.signal.aborted) return undefined;
      setSelectedSegment(detail);
      setLoadError(null);
      const first = detail.measurements[0];
      if (!detail.covered || first === undefined) {
        setHistory(null);
        return undefined;
      }
      const now = new Date();
      const hoursBack = step === 'PT1H' ? 24 : 3;
      const from = new Date(now.getTime() - hoursBack * 3_600_000).toISOString();
      return fetchTrafficHistory({ segmentId, siteId: segmentId === null ? first.siteId : null, from, to: now.toISOString(), step }, abort.signal)
        .then((h) => { if (!abort.signal.aborted) setHistory(h); });
    }).catch((err: unknown) => {
      if (!abort.signal.aborted) {
        setLoadError(err instanceof Error ? err.message : 'Erreur de lecture du tronçon');
      }
    });
    return () => { abort.abort(); };
  }, [segmentId, siteId, step, setSelectedSegment]);

  const fallback = demoSegmentDetail(measurements, segmentId, siteId);
  const detail = config.demo ? fallback : (storedDetail ?? fallback);
  const effectiveHistory = config.demo ? demoTrafficHistory(detail.measurements[0], step) : history;
  const primary = detail.measurements[0];
  const statusMeasurement = primary === undefined
    ? undefined
    : (primary.trafficStatus !== null ? primary : detail.measurements.find((m) => m.trafficStatus !== null));
  const source = primary === undefined ? undefined : sources.find((s) => s.id === primary.sourceId);
  const speeds = (effectiveHistory?.points ?? []).flatMap((p) => (p.speedKmh === null ? [] : [p.speedKmh]));

  return (
    <GlassPanel material="thick" depth="floating" className="detail segment-detail" aria-label="Détail du tronçon">
      <header>
        <div>
          <p className="eyebrow">Trafic routier</p>
          <h2>{primary?.roadRef !== null && primary?.roadRef !== undefined ? `${primary.roadRef} · ${primary.siteId}` : (segmentId ?? siteId ?? 'Tronçon')}</h2>
          {primary !== undefined && (
            <p className="station-meta">
              <span>{primary.operator ?? 'DIR'}</span>
              {primary.direction !== null && <span>{primary.direction}</span>}
              <span className="tag section-tag">{primary.nature === 'SIMULATED' ? 'simulé' : 'mesuré'}</span>
            </p>
          )}
        </div>
        <button ref={closeButton} type="button" className="icon-button" aria-label="Fermer le détail du tronçon"
          onClick={() => { useTrafficStore.getState().clearSelection(); }}>
          <Icon name="close" />
        </button>
      </header>

      {loadError !== null && <p className="note status-warn" role="status">{loadError}</p>}

      {!detail.covered || primary === undefined ? (
        <section className="traffic-uncovered" aria-label="Absence de couverture">
          <h3>Non couvert</h3>
          <p className="note">
            Aucune mesure de trafic ouverte n’est rattachée à ce tronçon (les vitesses DIR ne s’extrapolent pas au réseau concédé).
          </p>
        </section>
      ) : (
        <>
          <div className="traffic-freshness-row">
            <span className={`traffic-freshness-badge freshness-${primary.freshness.toLowerCase()}`}>
              {freshnessLabel(primary.freshness)}
            </span>
            <span className="note">
              Mesure : {formatTime(Date.parse(primary.observedAt))}
            </span>
          </div>

          <dl className="summary-grid station-key-metrics">
            <div><dt>Vitesse moyenne</dt><dd>{formatSpeed(primary.speedKmh)}</dd></div>
            <div><dt>Débit</dt><dd>{formatFlow(primary.flowVehPerHour)}</dd></div>
            <div><dt>Confiance</dt><dd>{primary.matchConfidence === null ? '–' : formatPercent(primary.matchConfidence)}</dd></div>
          </dl>

          <dl className="traffic-source-meta">
            {statusMeasurement !== undefined && (
              <>
                <dt>État du trafic</dt><dd>{trafficStatusLabel(statusMeasurement.trafficStatus)}</dd>
              </>
            )}
            <dt>Source</dt><dd>{source?.provider ?? primary.sourceId}</dd>
            <dt>Licence</dt><dd>{source?.licence ?? 'Licence Ouverte 2.0'}</dd>
            <dt>Rattachement</dt><dd>{primary.matchMethod ?? 'Non rattaché'}</dd>
          </dl>

          <section className="traffic-history-box" aria-label="Historique du tronçon">
            <div className="traffic-history-head">
              <h3>Historique</h3>
              <div className="traffic-step-toggle" role="group" aria-label="Pas d’historique">
                <button type="button" className="icon-button" aria-pressed={step === 'PT6M'} onClick={() => { setStep('PT6M'); }}>6 min</button>
                <button type="button" className="icon-button" aria-pressed={step === 'PT1H'} onClick={() => { setStep('PT1H'); }}>1 h</button>
              </div>
            </div>
            {speeds.length >= 2
              ? <Sparkline values={speeds} unit="Vitesse (km/h)" />
              : <p className="note">Série de vitesse insuffisante sur la période.</p>}
          </section>
        </>
      )}
    </GlassPanel>
  );
}
