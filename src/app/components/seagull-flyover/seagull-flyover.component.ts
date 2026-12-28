import { afterNextRender, Component, computed, effect, inject } from '@angular/core';
import { SeagullComponent } from '../seagull/seagull.component';
import { SeagullFlight, SeagullService } from '../../services/seagull.service';

/** Where one bird of a flight starts: how long it waits, how far below the lead it flies, its size */
interface Bird {
  delay: string;
  offset: string;
  size: number;
}

const FLIGHTS: Record<SeagullFlight, Bird[]> = {
  // Waits a moment so the visitor has seen the page before the bird crosses it
  solo: [{ delay: '0.6s', offset: '0rem', size: 1 }],
  // A V: the lead in the middle, then two smaller (further away) birds trailing above and below.
  // Kept within 3rem so the lowest bird stays clear of the homepage headline.
  flock: [
    { delay: '0s', offset: '1.5rem', size: 1 },
    { delay: '0.4s', offset: '0rem', size: 0.8 },
    { delay: '0.7s', offset: '3rem', size: 0.75 },
  ],
};

/**
 * Seagulls crossing the top of the screen: one on a visitor's first visit and each time the
 * home page opens, a flock when the logo is tapped five times (SeagullService decides).
 * Decorative - clicks pass straight through and screen readers skip it.
 */
@Component({
  selector: 'app-seagull-flyover',
  imports: [SeagullComponent],
  templateUrl: './seagull-flyover.component.html',
  styleUrl: './seagull-flyover.component.css'
})
export class SeagullFlyoverComponent {
  private seagulls = inject(SeagullService);

  /** The id names the flight, so a new flight redraws the birds and their crossing starts over */
  readonly birds = computed(() => {
    const flight = this.seagulls.flight();
    return flight ? FLIGHTS[flight].map((bird, i) => ({ ...bird, id: `${flight}-${i}` })) : [];
  });

  private crossings = 0;

  constructor() {
    effect(() => {
      this.seagulls.flight();
      this.crossings = 0;
    });
    // Runs only in the browser, so the prerendered pages never contain a bird
    afterNextRender(() => this.seagulls.greetFirstVisit());
  }

  /** Each bird reports the end of its crossing; the wingbeat and bobbing loops never end */
  crossed(event: AnimationEvent): void {
    // Angular scopes keyframe names to the component, so match the end of the name
    if (!event.animationName.endsWith('seagull-cross')) return;
    this.crossings++;
    if (this.crossings >= this.birds().length) {
      this.seagulls.land();
    }
  }
}
