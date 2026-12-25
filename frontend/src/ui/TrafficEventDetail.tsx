import { useEffect, useRef } from 'react';
import { config } from '../config';
import { eventTypeLabel, severityLabel } from '../traffic/trafficLabels';
import { eventState } from '../traffic/trafficEvents';
import type { EventPhase } from '../traffic/trafficEvents';
import { useTrafficStore } from '../traffic/trafficStore';
import { formatDateTime } from './format';
import { Icon } from './Icon';
import { GlassPanel } from './Spatial';

const PHASE_LABELS: Record<EventPhase, string> = { planned: 'Prévu', active: 'En cours', ended: 'Terminé' };

/** Fiche d'événement routier DIR (chantier, accident, bouchon, coupure). */
export function TrafficEventDetail() {
  const eventId = useTrafficStore((s) => s.selectedEventId);
  const events = useTrafficStore((s) => s.events);
  const closeButton = useRef<HTMLButtonElement>(null);

  const event = eventId === null ? undefined : events.find((e) => e.id === eventId);

  useEffect(() => {
    if (event !== undefined) closeButton.current?.focus({ preventScroll: true });
  }, [event]);

  if (event === undefined) {
    return null;
  }

  const { phase, record } = eventState(event);
  const descriptions = event.records.flatMap((r) => r.descriptions ?? []);

  return (
    <GlassPanel material="thick" depth="floating" className="detail traffic-event-detail" aria-label="Détail de l’événement routier">
      <header>
        <div>
          <p className="eyebrow">Événement routier (DIR)</p>
          <h2>{record === undefined ? 'Événement routier' : eventTypeLabel(record.type)}</h2>
          <p className="station-meta">
            {record?.roadRef !== null && record?.roadRef !== undefined && <span>{record.roadRef}</span>}
            {record?.prRef !== null && record?.prRef !== undefined && <span>{record.prRef}</span>}
            <span className="tag section-tag">{config.demo ? 'simulé' : 'observé'}</span>
          </p>
        </div>
        <button ref={closeButton} type="button" className="icon-button" aria-label="Fermer l’événement routier"
          onClick={() => { useTrafficStore.getState().selectEvent(null); }}>
          <Icon name="close" />
        </button>
      </header>

      <dl className="traffic-source-meta">
        <dt>État</dt><dd>{PHASE_LABELS[phase]}</dd>
        <dt>Gravité</dt><dd>{severityLabel(event.severity)}</dd>
        <dt>Début</dt><dd>{formatDateTime(record?.startedAt)}</dd>
        <dt>Fin prévue</dt><dd>{formatDateTime(record?.expectedEndAt)}</dd>
        <dt>Source</dt><dd>Bison Futé – DIR · Licence Ouverte 2.0</dd>
      </dl>

      {descriptions.length > 0 && (
        <ul className="traffic-event-descriptions">
          {descriptions.map((text, index) => <li key={index}>{text}</li>)}
        </ul>
      )}
    </GlassPanel>
  );
}
