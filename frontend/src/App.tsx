import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { LOGIN_URL, checkSession } from './auth/session';
import { loadCapabilities } from './capabilities';
import { trackReplayProvenance } from './history/replayProvenance';
import { config } from './config';
import { DemoEventSource } from './demo/demoEventSource';
import { buildDemoCoverage, buildDemoEvents, buildDemoMeasurements, buildDemoSources } from './demo/demoTraffic';
import { buildAxisGroups } from './map/axes';
import type { AxisGroup } from './map/axes';
import type { MapController } from './map/mapController';
import { loadStations } from './map/referentiel';
import { liveOd } from './od/odApi';
import { OdPoller } from './od/odPoller';
import type { StationCollection } from './map/referentiel';
import { startRealtime } from './realtime/runtime';
import { ReplaySession } from './replay/replaySession';
import type { EventSourceFactory } from './realtime/streamClient';
import { StationStore } from './state/stationStore';
import { startUrlSync } from './state/urlSync';
import { useUiStore } from './state/uiStore';
import { AlertBanner } from './ui/AlertBanner';
import { AxisFocusChip } from './ui/AxisFocusChip';
import { DiagnosticPanel } from './ui/DiagnosticPanel';
import { MapView } from './ui/MapView';
import { MapLegend } from './ui/MapLegend';
import { SidePanel } from './ui/SidePanel';
import { StationDetail } from './ui/StationDetail';
import { formatTime } from './ui/format';
import { ReplayBar } from './ui/ReplayBar';
import type { ReplayControls } from './ui/ReplayBar';
import { StationTooltip } from './ui/StationTooltip';
import { ABOUT_HASH, AboutDialog } from './ui/AboutDialog';
import { Tour } from './ui/Tour';
import { applyPalette } from './ui/paletteStorage';
import { hasSeenTour } from './ui/tourStorage';
import { useCompact } from './ui/useCompact';
import { ActiveFilters } from './ui/ActiveFilters';
import { SegmentDetail } from './ui/SegmentDetail';
import { TopBar } from './ui/TopBar';
import { ProvenanceBanner } from './ui/ProvenanceBanner';
import { TrafficEventDetail } from './ui/TrafficEventDetail';
import { TrafficSourcesPanel } from './ui/TrafficSourcesPanel';
import { fetchTrafficCoverage, fetchTrafficEvents, fetchTrafficMeasurements, fetchTrafficSources } from './traffic/trafficApi';
import { useTrafficStore } from './traffic/trafficStore';

function streamFactory(stations: StationCollection): EventSourceFactory {
  if (config.demo) {
    const demoStations = stations.features.map((f) => ({
      id: f.properties.id,
      lanes: f.properties.lanes,
      coordinates: f.geometry.coordinates as [number, number],
    }));
    return () => new DemoEventSource(demoStations);
  }
  return (url) => new EventSource(url, { withCredentials: true });
}

function Dashboard({ stations }: { readonly stations: StationCollection }) {
  const store = useMemo(() => new StationStore(stations.features.map((f) => f.properties.id)), [stations]);
  const controller = useRef<MapController | null>(null);
  const onReady = useCallback((c: MapController | null) => { controller.current = c; }, []);
  const stopLive = useRef<(() => void) | null>(null);
  const session = useRef<ReplaySession | null>(null);
  const stopReplayProvenance = useRef<(() => void) | null>(null);
  const mode = useUiStore((s) => s.mode);
  const replay = useUiStore((s) => s.replay);
  const connection = useUiStore((s) => s.connection);
  const compact = useCompact();
  const drawerOpen = useUiStore((s) => s.drawerOpen);
  const aboutOpen = useUiStore((s) => s.aboutOpen);
  const odLayer = useUiStore((s) => s.layers.od);
  const odFilters = useUiStore((s) => s.odFilters);
  const selectedIndex = useUiStore((s) => s.selectedIndex);
  const trafficActive = useTrafficStore((s) => s.measuredLayer || s.eventsLayer || s.sourcesOpen);

  useEffect(() => {
    if (selectedIndex !== null) {
      useTrafficStore.getState().clearSelection();
      useTrafficStore.getState().setSourcesOpen(false);
    }
  }, [selectedIndex]);

  useEffect(() => {
    if (config.demo) {
      const storeTraffic = useTrafficStore.getState();
      storeTraffic.setMeasurements(buildDemoMeasurements());
      storeTraffic.setEvents(buildDemoEvents());
      storeTraffic.setSources(buildDemoSources());
      storeTraffic.setCoverage(buildDemoCoverage());
      return undefined;
    }
    if (mode !== 'live' || !trafficActive) {
      return undefined;
    }
    let disposed = false;
    let timer: ReturnType<typeof setTimeout> | undefined;
    let abort: AbortController | undefined;
    const refresh = async () => {
      if (document.hidden) {
        if (!disposed) timer = setTimeout(() => { void refresh(); }, 30_000);
        return;
      }
      abort = new AbortController();
      try {
        const [measurements, events, sources, coverage] = await Promise.all([
          fetchTrafficMeasurements(abort.signal),
          fetchTrafficEvents(abort.signal),
          fetchTrafficSources(abort.signal),
          fetchTrafficCoverage(abort.signal),
        ]);
        if (!disposed) {
          const t = useTrafficStore.getState();
          t.setMeasurements(measurements);
          t.setEvents(events);
          t.setSources(sources);
          t.setCoverage(coverage);
        }
      } catch (err) {
        if (!disposed && !(err instanceof DOMException && err.name === 'AbortError')) {
          useTrafficStore.getState().setError(err instanceof Error ? err.message : 'Erreur de lecture du trafic');
        }
      } finally {
        if (!disposed) timer = setTimeout(() => { void refresh(); }, 30_000);
      }
    };
    void refresh();
    return () => { disposed = true; clearTimeout(timer); abort?.abort(); };
  }, [mode, trafficActive]);

  useEffect(() => {
    if (config.demo) return undefined;
    let disposed = false;
    let timer: ReturnType<typeof setTimeout> | undefined;
    let request: AbortController | undefined;
    const refresh = async () => {
      if (document.hidden) {
        if (!disposed) timer = setTimeout(() => { void refresh(); }, 10_000);
        return;
      }
      request = new AbortController();
      const timeout = setTimeout(() => { request?.abort(); }, 8_000);
      try {
        const capabilities = await loadCapabilities(request.signal);
        if (!disposed) useUiStore.getState().setCapabilities(capabilities);
      } catch {
        if (!disposed) useUiStore.getState().setCapabilities(null);
      } finally {
        clearTimeout(timeout);
        if (!disposed) timer = setTimeout(() => { void refresh(); }, 10_000);
      }
    };
    void refresh();
    return () => { disposed = true; clearTimeout(timer); request?.abort(); };
  }, []);

  /** Flux O/D filtrés par le serveur (hors démonstration) : relus toutes les 10 s, et aussitôt à chaque changement de filtre. */
  useEffect(() => {
    const ui = useUiStore.getState;
    if (config.demo) {
      return undefined;
    }
    ui().setOdSource('rest');
    if (mode !== 'live' || !odLayer) {
      return undefined;
    }
    const poller = new OdPoller({
      fetch: liveOd,
      onView: (view) => { ui().setOdView(view); },
      onError: (error) => { ui().setOdError(error instanceof Error ? error.message : 'erreur inconnue'); },
    });
    poller.start(odFilters);
    return () => { poller.stop(); };
  }, [mode, odLayer, odFilters]);

  useEffect(() => { session.current?.refreshOd(); }, [odFilters]);

  /** Tiroir (petit écran) : Échap le ferme et rend le focus au bouton ; à l'ouverture, le focus va à la recherche ; il se ferme au retour en grand écran. */
  useEffect(() => {
    if (!compact) {
      useUiStore.getState().setDrawerOpen(false);
      return undefined;
    }
    if (!drawerOpen) {
      return undefined;
    }
    document.getElementById('station-search')?.focus();
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Tab' && !useUiStore.getState().tourActive && !useUiStore.getState().aboutOpen) {
        const controls = Array.from(document.querySelectorAll<HTMLElement>('#side-panel button, #side-panel input, #side-panel select, #side-panel summary'))
          .filter((element) => !element.closest('[inert]') && !element.hasAttribute('disabled') && element.getClientRects().length > 0);
        const first = controls[0];
        const last = controls[controls.length - 1];
        if (event.shiftKey && (document.activeElement === first || !document.getElementById('side-panel')?.contains(document.activeElement))) {
          event.preventDefault(); last?.focus();
        } else if (!event.shiftKey && (document.activeElement === last || !document.getElementById('side-panel')?.contains(document.activeElement))) {
          event.preventDefault(); first?.focus();
        }
      }
      if (event.key === 'Escape' && !useUiStore.getState().tourActive) {
        useUiStore.getState().setDrawerOpen(false);
        document.getElementById('drawer-toggle')?.focus();
      }
    };
    window.addEventListener('keydown', onKey);
    return () => { window.removeEventListener('keydown', onKey); };
  }, [compact, drawerOpen]);

  /** L'aide a une adresse (#a-propos) : lien partageable, et le bouton « précédent » la referme. */
  useEffect(() => {
    const sync = () => { useUiStore.getState().setAboutOpen(window.location.hash === ABOUT_HASH); };
    sync();
    window.addEventListener('hashchange', sync);
    return () => { window.removeEventListener('hashchange', sync); };
  }, []);
  const previousAbout = useRef(aboutOpen);
  useEffect(() => {
    // Seulement aux changements : au montage, l'adresse peut déjà porter #a-propos avant que l'état l'ait lue.
    if (previousAbout.current === aboutOpen) {
      return;
    }
    previousAbout.current = aboutOpen;
    const here = window.location.pathname + window.location.search;
    if (aboutOpen && window.location.hash !== ABOUT_HASH) {
      window.history.pushState(null, '', here + ABOUT_HASH);
    } else if (!aboutOpen && window.location.hash === ABOUT_HASH) {
      window.history.replaceState(null, '', here);
    }
  }, [aboutOpen]);

  /** Première visite : proposer la visite guidée une fois l'écran posé (jamais si l'aide est déjà ouverte par son adresse). */
  useEffect(() => {
    if (hasSeenTour() || window.location.hash === ABOUT_HASH) {
      return undefined;
    }
    const timer = setTimeout(() => { useUiStore.getState().setTourActive(true); }, 1_200);
    return () => { clearTimeout(timer); };
  }, []);

  /** Flux coupé durablement : si la session a expiré (401), on relance la connexion plutôt que de reconnecter indéfiniment. */
  useEffect(() => {
    if (config.demo || connection === 'open') {
      return undefined;
    }
    const abort = new AbortController();
    const timer = setTimeout(() => {
      checkSession(fetch, abort.signal).then((result) => {
        if (!abort.signal.aborted && result.kind === 'login') window.location.assign(LOGIN_URL);
      }, () => { /* serveur injoignable : la reconnexion continue */ });
    }, 15_000);
    return () => { abort.abort(); clearTimeout(timer); };
  }, [connection]);

  const startLive = useCallback(() => {
    stopLive.current = startRealtime({
      url: config.streamUrl,
      store,
      factory: streamFactory(stations),
      onData: () => { controller.current?.onData(); },
      onReferentielChanged: () => { window.location.reload(); },
    });
  }, [stations, store]);

  useEffect(() => {
    startLive();
    return () => {
      stopLive.current?.();
      session.current?.dispose();
      stopReplayProvenance.current?.();
    };
  }, [startLive]);

  /** Relecture : le flux temps réel est suspendu (le store ne sert qu'une source à la fois), puis repris par un snapshot. */
  const replayControls = useMemo<ReplayControls>(() => {
    const ui = useUiStore.getState;
    const backToLive = () => {
      stopReplayProvenance.current?.();
      stopReplayProvenance.current = null;
      ui().setReplayProvenance('UNKNOWN');
      session.current?.dispose();
      session.current = null;
      ui().setMode('live');
      ui().setReplay({ status: 'paused', time: null, error: null, from: null, to: null });
      startLive();
    };
    return {
      start: (from, durationMinutes, speed) => {
        const error = ReplaySession.validate({ from, durationMinutes, speed }, Date.now());
        if (error !== null) {
          ui().setReplay({ status: 'error', error });
          return;
        }
        stopLive.current?.();
        stopLive.current = null;
        stopReplayProvenance.current?.();
        stopReplayProvenance.current = trackReplayProvenance(from, new Date(from.getTime() + durationMinutes * 60_000),
          (nature) => { ui().setReplayProvenance(nature); });
        ui().setMode('replay');
        ui().setReplay({ speed, error: null, from: from.toISOString(), to: new Date(from.getTime() + durationMinutes * 60_000).toISOString() });
        const replaySession = new ReplaySession(store, {
          onData: () => { controller.current?.onData(); },
          onTime: (time) => { ui().setWatermark(time.toISOString()); ui().setReplay({ time: time.toISOString() }); },
          onStatus: (status, message) => { ui().setReplay({ status, error: message ?? null }); },
          onOd: (view) => { ui().setOdView(view); },
          odFilters: () => ui().odFilters,
        });
        session.current = replaySession;
        replaySession.load({ from, durationMinutes, speed }).then(() => { replaySession.play(); }, () => {
          backToLive();
          ui().setReplay({ status: 'error' });
        });
      },
      playPause: () => {
        if (ui().replay.status === 'playing') {
          session.current?.pause();
        } else if (ui().replay.status !== 'ended') {
          session.current?.play();
        }
      },
      setSpeed: (speed) => {
        session.current?.setSpeed(speed);
        ui().setReplay({ speed });
      },
      backToLive,
    };
  }, [store, startLive]);

  const focus = useCallback((index: number) => {
    useUiStore.getState().setDrawerOpen(false);
    useUiStore.getState().select(index);
    controller.current?.setSelected(index, true);
  }, []);

  const focusAxis = useCallback((group: AxisGroup) => {
    const ui = useUiStore.getState();
    ui.setDrawerOpen(false);
    // Le filtre « Axe » se pose, sans jamais se retirer ; la puce « Revenir à la vue d'ensemble » défait le tout.
    ui.focusAxis(group.id, group.value);
    controller.current?.focusAxis(group.stations);
  }, []);

  const focusConcession = useCallback(async (code: string) => {
    const focused = controller.current === null ? false : await controller.current.focusConcession(code);
    if (focused) {
      const ui = useUiStore.getState();
      if (ui.drawerOpen) {
        ui.setDrawerOpen(false);
        document.getElementById('drawer-toggle')?.focus();
      }
    }
    return focused;
  }, []);

  /** Lien partageable : l'adresse reflète la gare, l'autoroute et les couches affichées ; l'ouvrir les reproduit. */
  useEffect(() => startUrlSync({
    stationIds: stations.features.map((f) => f.properties.id),
    axisGroups: buildAxisGroups(stations),
    showStation: (index) => { controller.current?.setSelected(index, index !== null); },
    showAxis: (group) => { controller.current?.focusAxis(group.stations); },
  }), [stations]);

  /** Échap revient à l'affichage d'avant la recherche d'une autoroute (hors saisie et fenêtres ouvertes). */
  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      const ui = useUiStore.getState();
      const target = event.target as HTMLElement | null;
      const typing = target !== null && (target.isContentEditable || ['INPUT', 'SELECT', 'TEXTAREA'].includes(target.tagName));
      if (event.key !== 'Escape' || typing || ui.axisFocus === null || ui.aboutOpen || ui.tourActive || ui.drawerOpen) {
        return;
      }
      ui.clearAxisFocus();
      controller.current?.resetView();
    };
    window.addEventListener('keydown', onKey);
    return () => { window.removeEventListener('keydown', onKey); };
  }, []);

  /** « / » met le focus sur la recherche (et ouvre le tiroir sur petit écran), sauf pendant une saisie ou devant une fenêtre ouverte. */
  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      const target = event.target as HTMLElement | null;
      const typing = target !== null && (target.isContentEditable || ['INPUT', 'SELECT', 'TEXTAREA'].includes(target.tagName));
      const ui = useUiStore.getState();
      if (event.key !== '/' || event.ctrlKey || event.metaKey || event.altKey || typing || ui.aboutOpen || ui.tourActive) {
        return;
      }
      event.preventDefault();
      if (compact && !ui.drawerOpen) {
        ui.setDrawerOpen(true);
      } else {
        document.getElementById('station-search')?.focus();
      }
    };
    window.addEventListener('keydown', onKey);
    return () => { window.removeEventListener('keydown', onKey); };
  }, [compact]);

  return (
    <div className="app">
      <div className="banners">
      <ProvenanceBanner />
      {mode === 'replay' && (
        <div className="replay-banner" role="note">
          RELECTURE — données historiques · {formatTime(replay.time)} (heure de Paris) · ×{replay.speed}
        </div>
      )}
      </div>
      <TopBar store={store} />
      <AlertBanner stationCount={store.size} />
      <SidePanel stations={stations} store={store} onFocus={focus} onFocusAxis={focusAxis} onFocusConcession={focusConcession} onFocusFlow={(flow) => { useUiStore.getState().setDrawerOpen(false); controller.current?.focusFlow(flow); }}
        onResetView={() => { controller.current?.resetView(); }} />
      {compact && drawerOpen && <div className="drawer-backdrop" aria-hidden="true" onClick={() => { useUiStore.getState().setDrawerOpen(false); document.getElementById('drawer-toggle')?.focus(); }} />}
      <main className="map-area" id="main-map" aria-label="Supervision cartographique" data-tour="map" inert={compact && drawerOpen}>
        <MapView stations={stations} store={store} onReady={onReady} />
        {compact && <nav className="mobile-map-tools" aria-label="Outils de la carte">
          <button type="button" className="icon-button" aria-controls="side-panel" aria-expanded={drawerOpen} onClick={() => { useUiStore.getState().setDrawerOpen(true); }}>Rechercher</button>
          <button type="button" className="icon-button" aria-controls="side-panel" aria-expanded={drawerOpen} onClick={() => {
            useUiStore.getState().setOpenSection('layers');
            useUiStore.getState().setDrawerOpen(true);
            requestAnimationFrame(() => { document.querySelector<HTMLButtonElement>('.section-toggle[aria-controls="section-layers"]')?.focus(); });
          }}>Couches et filtres</button>
        </nav>}
        {!(compact && drawerOpen) && <ActiveFilters stations={stations} />}
        <MapLegend />
        <AxisFocusChip onBack={() => { controller.current?.resetView(); }} />
        <StationTooltip stations={stations} store={store} />
        <StationDetail stations={stations} store={store} onFocusStation={focus}
          onFocusFlow={(flow) => { controller.current?.focusFlow(flow); }} />
        <SegmentDetail />
        <TrafficEventDetail />
        {!config.demo && <ReplayBar controls={replayControls} />}
        <DiagnosticPanel store={store} />
        <TrafficSourcesPanel />
      </main>
      <AboutDialog />
      <Tour />
    </div>
  );
}

export function App() {
  const palette = useUiStore((s) => s.palette);
  useEffect(() => { applyPalette(palette); }, [palette]);
  const reducedMotion = useUiStore((s) => s.reducedMotion);
  // Les transitions de l'interface suivent « Réduire les animations » (feuille de style), comme la carte.
  useEffect(() => {
    if (reducedMotion) {
      document.documentElement.dataset.reducedMotion = 'true';
    } else {
      delete document.documentElement.dataset.reducedMotion;
    }
  }, [reducedMotion]);
  const [stations, setStations] = useState<StationCollection | null>(null);
  const [error, setError] = useState<string | null>(null);

  const [redirecting, setRedirecting] = useState(false);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const abort = new AbortController();
    let timedOut = false;
    const timeout = setTimeout(() => { timedOut = true; abort.abort(); }, 15_000);
    const fail = (e: unknown) => {
      if (!abort.signal.aborted || timedOut) {
        setError(timedOut ? 'Le serveur met trop de temps à répondre. Vérifiez que les services sont démarrés.'
          : e instanceof Error ? e.message : 'Le serveur est momentanément indisponible.');
      }
    };
    // Hors démonstration, l'identité est vérifiée avant toute donnée : sans session, on lance la connexion OIDC.
    const session = config.demo ? Promise.resolve(null) : checkSession(fetch, abort.signal);
    session.then((result) => {
      if (result?.kind === 'login') {
        setRedirecting(true);
        window.location.assign(LOGIN_URL);
        return undefined;
      }
      useUiStore.getState().setMe(result?.me ?? null);
      return loadStations(config.stationsUrl, abort.signal).then(setStations);
    }).catch(fail).finally(() => { clearTimeout(timeout); });
    return () => { clearTimeout(timeout); abort.abort(); };
  }, [attempt]);

  if (error !== null) {
    return <main className="error"><section className="startup-error" role="alert">
      <h1>Connexion à l’application impossible</h1>
      <p>La carte pourra s’ouvrir dès que le serveur et son référentiel seront disponibles.</p>
      <p className="note">{error}</p>
      <button type="button" className="icon-button primary" onClick={() => { setError(null); setRedirecting(false); setAttempt((value) => value + 1); }}>Réessayer</button>
    </section></main>;
  }
  if (redirecting) {
    return <div className="loading">Redirection vers la connexion…</div>;
  }
  return stations === null ? <main className="startup-loading" aria-busy="true"><div className="loading-brand">Autoroutes<span className="brand-dot">.</span></div><p role="status">Chargement du référentiel…</p><div className="workspace-skeleton" aria-hidden="true"><div /><div /></div></main> : <Dashboard stations={stations} />;
}
