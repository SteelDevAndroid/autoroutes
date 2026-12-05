import type { OdFilters, OdView } from './odTypes';

export const OD_POLL_MS = 10_000;
const OD_MAX_BACKOFF_MS = 60_000;

export interface OdPollerOptions {
  readonly fetch: (filters: OdFilters, signal: AbortSignal) => Promise<OdView>;
  readonly onView: (view: OdView) => void;
  readonly onError: (error: unknown) => void;
}

/**
 * Lecture périodique des flux O/D filtrés (le serveur les recalcule toutes les 10 s).
 * Un changement de filtre relance aussitôt la lecture et abandonne celle en cours : une réponse tardive
 * d'anciens filtres ne remplace jamais la vue courante.
 */
export class OdPoller {
  private timer: ReturnType<typeof setTimeout> | null = null;
  private abort: AbortController | null = null;
  private filters: OdFilters | null = null;
  private generation = 0;
  private failures = 0;

  constructor(private readonly options: OdPollerOptions) {}

  start(filters: OdFilters): void {
    this.stop();
    this.filters = filters;
    this.failures = 0;
    this.poll();
  }

  stop(): void {
    this.generation++;
    if (this.timer !== null) {
      clearTimeout(this.timer);
      this.timer = null;
    }
    this.abort?.abort();
    this.abort = null;
    this.filters = null;
  }

  private poll(): void {
    const filters = this.filters;
    if (filters === null) {
      return;
    }
    if (this.timer !== null) {
      clearTimeout(this.timer);
      this.timer = null;
    }
    this.abort?.abort();
    const abort = new AbortController();
    this.abort = abort;
    const gen = this.generation;
    this.options.fetch(filters, abort.signal).then(
      (view) => {
        if (abort.signal.aborted || gen !== this.generation) return;
        this.failures = 0;
        this.options.onView(view);
        this.scheduleNext(gen);
      },
      (error: unknown) => {
        if (abort.signal.aborted || gen !== this.generation) return;
        this.failures++;
        this.options.onError(error);
        this.scheduleNext(gen);
      },
    );
  }

  private scheduleNext(gen: number): void {
    if (gen !== this.generation || this.filters === null) {
      return;
    }
    const delay = Math.min(OD_MAX_BACKOFF_MS, OD_POLL_MS * 2 ** Math.min(this.failures, 3));
    this.timer = setTimeout(() => {
      if (gen === this.generation) {
        this.poll();
      }
    }, delay);
  }
}
