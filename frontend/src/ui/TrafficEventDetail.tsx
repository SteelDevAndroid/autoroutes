import { useEffect, useRef } from 'react';
import { config } from '../config';
import { eventTypeLabel, severityLabel } from '../traffic/trafficLabels';
import { useTrafficStore } from '../traffic/trafficStore';
import { formatTime } from './format';
import { Icon } from './Icon';
import { GlassPanel } from './Spatial';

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

  const record = event.records[0];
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
        <dt>Gravité</dt><dd>{severityLabel(event.severity)}</dd>
        <dt>Début</dt><dd>{record?.startedAt !== null && record?.startedAt !== undefined ? formatTime(Date.parse(record.startedAt)) : '–'}</dd>
        <dt>Fin prévue</dt><dd>{record?.expectedEndAt !== null && record?.expectedEndAt !== undefined ? formatTime(Date.parse(record.expectedEndAt)) : '–'}</dd>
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
