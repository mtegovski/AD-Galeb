import { Injectable, signal } from '@angular/core';

/** Set once the seagull has greeted this browser, so the greeting happens only on the first visit */
const SEEN_KEY = 'galeb.seagullSeen';
/** Taps on the logo that call the flock, and the time they must fall within */
const TAPS_FOR_FLOCK = 5;
const TAP_WINDOW_MS = 3000;

/** One seagull greeting a first visit or the home page, or the flock called by tapping the logo */
export type SeagullFlight = 'solo' | 'flock';

/**
 * "Galeb" means seagull. Decides when seagulls fly across the screen; the flyover component
 * draws them. Visitors who asked their device to reduce motion never get a flight.
 */
@Injectable({
  providedIn: 'root'
})
export class SeagullService {
  private readonly current = signal<SeagullFlight | null>(null);
  readonly flight = this.current.asReadonly();

  private taps: number[] = [];

  /** Call in the browser only: one seagull flies the first time this browser opens the site */
  greetFirstVisit(): void {
    if (this.reducedMotion()) return;
    try {
      if (localStorage.getItem(SEEN_KEY)) return;
      localStorage.setItem(SEEN_KEY, '1');
    } catch {
      // Without storage the bird could not tell it already flew, and would fly on every page
      return;
    }
    this.current.set('solo');
  }

  /**
   * Call in the browser only: one seagull flies each time the home page opens, on every visit.
   * A flight already in the air (the first-visit bird, or the flock) is left to finish.
   */
  greetHome(): void {
    if (this.reducedMotion() || this.current()) return;
    this.current.set('solo');
  }

  /** A tap on the header logo; five within three seconds call the flock */
  tapLogo(now: number = Date.now()): void {
    this.taps = [...this.taps, now].filter(time => now - time < TAP_WINDOW_MS);
    if (this.taps.length < TAPS_FOR_FLOCK) return;

    this.taps = [];
    if (!this.reducedMotion()) {
      this.current.set('flock');
    }
  }

  /** The birds have left the screen */
  land(): void {
    this.current.set(null);
  }

  private reducedMotion(): boolean {
    return window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  }
}
