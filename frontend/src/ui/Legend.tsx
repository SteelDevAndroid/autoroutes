import { useAppearanceStore } from '../state/appearanceStore';
import { themeFor } from '../map/theme';
import { useUiStore } from '../state/uiStore';
import { useTrafficStore } from '../traffic/trafficStore';
import { Section } from './Section';
import { formatCount } from './format';
import { legendRows, segmentScale } from './legendModel';
import { trafficMotionMessage, trafficMotionState } from '../animation/trafficMotion';

/** Légende contextuelle : une ligne par couche affichée, avec la nature (observé ou estimé) de ce qu'elle montre. */
export function LegendContent({ location = 'panel' }: { readonly location?: 'panel' | 'map' }) {
  const mode = useUiStore((s) => s.mode);
  const motionState = useUiStore(trafficMotionState);
  const selectedLayers = useUiStore((s) => s.layers);
  const overview = useUiStore((s) => s.trafficOverview);
  const layers = overview ? { ...selectedLayers, od: false, segments: true } : selectedLayers;
  const scheme = useAppearanceStore((state) => state.scheme);
  const theme = themeFor(useUiStore((s) => s.palette), scheme);
  const kinds = useUiStore((s) => s.kinds);
  const segments = useUiStore((s) => s.segments);
  const reference = useUiStore((s) => s.segmentReference);
  const measuredTraffic = useTrafficStore((s) => s.measuredLayer);
  const trafficEvents = useTrafficStore((s) => s.eventsLayer);
  const scale = segmentScale(segments?.loads ?? [], reference);
  const rows = legendRows(layers, { echangeur: kinds.has('ECHANGEUR'), pleineVoie: kinds.has('PLEINE_VOIE') },
    { measured: measuredTraffic, events: trafficEvents });
  return (
    <>
      {rows.length === 0 && <p className="note">Aucune couche affichée.</p>}
      {rows.includes('echangeur') && <div className="legend-row"><span className="swatch" style={{ background: theme.stationEchangeur }} /> Gare d’échangeur</div>}
      {rows.includes('pleine-voie') && <div className="legend-row"><span className="swatch" style={{ background: theme.stationPleineVoie, outline: `2px solid ${theme.stationStroke}` }} /> Barrière pleine voie</div>}
      {rows.includes('stale') && <div className="legend-row"><span className="swatch" style={{ background: theme.stationStale }} /> Gare sans données récentes</div>}
      {layers.stations && <p className="note">Activité : surface du cercle ∝ passages sur 1 h. Halo bref = nouveaux passages. Anneau large = gare sélectionnée.</p>}
      {layers.stations && mode === 'live' && <div className="legend-row"><span className="anomaly-swatch" aria-hidden="true" /> Contour d’alerte : anomalies signalées. Criticité et nombre au survol ou dans la fiche.</div>}
      {rows.includes('axes') && <div className="legend-row"><span className="axis-label axis-label-sample" aria-hidden="true">A7</span> Nom d’autoroute : survol = ses gares, clic = filtre « Axe » des flux</div>}
      {rows.includes('od') && <div className="legend-row"><span className="swatch-flow" aria-hidden="true" style={{ color: theme.odFlow }}>➜</span> Flux O/D reçu (≥ 3 véh. sur 1 h), atténué → soutenu = origine → destination</div>}
      {rows.includes('od') && <p className="note">Points rapprochés : volume plus élevé. Leur vitesse est illustrative. Une flèche indique le sens et son libellé donne le volume sur 1 h.</p>}
      {rows.includes('od') && <p className="note">Vue nationale statique ; zoomez pour voir les flux moyens et forts en mouvement, puis les petits flux en vue locale.</p>}
      {rows.includes('od') && trafficMotionMessage[motionState] !== null && <p className="note">{trafficMotionMessage[motionState]}</p>}
      {rows.includes('od') && <p className="note">Tracés routiers : itinéraires estimés. Sans tracé disponible, les arcs courbes représentent des liaisons schématiques.</p>}
      {overview && selectedLayers.od && <p className="note">En vue nationale, la charge estimée remplace les tracés des flux. Zoomez pour retrouver les flux O/D.</p>}
      {rows.includes('segments') && (
        <div className="legend-scale" data-testid={location === 'panel' ? 'segment-scale' : undefined}>
          <div className="legend-row"><span className="swatch-line swatch-dashed" style={{ borderColor: theme.segmentRamp[3] }} /> Charge de tronçon <strong>estimée</strong>, sur 1 h</div>
          <div className="scale-bar" aria-hidden="true" style={{ background: `linear-gradient(to right, ${theme.segmentRamp.join(', ')})` }} />
          {scale === null
            ? <p className="note">Échelle disponible à la première estimation.</p>
            : (
              <>
                <div className="scale-ticks" aria-hidden="true">{scale.ticks.map((t, i) => <span key={i}>{i === scale.ticks.length - 1 ? `≥ ${formatCount(t)}` : formatCount(t)}</span>)}</div>
                <p className="note">Véhicules par tronçon et par heure ; échelle de couleur stable pour comparer les mises à jour. Tirets sur la carte : estimation.</p>
              </>
            )}
        </div>
      )}
      {(layers.od || layers.segments) && <p className="note">Données de péage : le trafic gratuit et les trajets entre deux gares ne sont pas mesurés.</p>}
      {rows.includes('measured-traffic') && (
        <div className="legend-scale">
          <div className="legend-row">
            <span className="swatch-line" style={{ borderColor: theme.trafficFree }} /> Trafic routier <strong>mesuré</strong> (DIR)
          </div>
          <p className="note">Fluide (≥ 85 km/h), ralenti (&lt; 85 km/h), dense (&lt; 50 km/h), périmé (atténué). Sans mesure (concédé) : neutre.</p>
        </div>
      )}
      {rows.includes('traffic-events') && (
        <div className="legend-row">
          <span className="swatch" style={{ background: theme.trafficEventHigh }} /> Événements routiers DIR (gravité forte / moyenne / faible ; prévus en transparence)
        </div>
      )}
    </>
  );
}

/** Explications complètes accessibles depuis le panneau d’exploration. */
export function Legend() {
  return <Section id="legend" title="Légende"><LegendContent /></Section>;
}
