import { afterNextRender, Component, ElementRef, inject, Injector, signal, viewChild } from '@angular/core';
import { SeagullComponent } from '../seagull/seagull.component';

/** A point the seagull flies through, in pixels from the flight's top-left corner */
export interface FlightPoint {
  x: number;
  y: number;
}

export interface FlightKeyframe {
  offset: number;
  translate: string;
  opacity: number;
  easing: string;
}

/** Each hop between stops takes at most this long, and all hops together at most FLIGHT_MAX_MS.
 *  Unhurried enough for the eye to follow the bird, even on the longest routes. */
const HOP_MAX_MS = 650;
const FLIGHT_MAX_MS = 3000;
/** A short stop at each stop on the way, like the bus; all of them together at most PAUSES_MAX_MS */
const PAUSE_MS = 130;
const PAUSES_MAX_MS = 520;
const APPEAR_MS = 180;
/** How far above a top-anchored stop the bird flies, so it clears the stop's text */
const TOP_LIFT_PX = 10;
const FADE_MS = 300;

/**
 * The keyframes for a flight through the stops: appear just above the first stop, hop from
 * stop to stop pausing at each, and fade out at the last. Positions centre a bird of the
 * given size on each point. However many stops, the whole flight takes at most 4 seconds.
 */
export function flightPath(stops: FlightPoint[], birdWidth: number, birdHeight: number) {
  const hops = stops.length - 1;
  const hopMs = Math.min(HOP_MAX_MS, FLIGHT_MAX_MS / hops);
  const pauseMs = hops > 1 ? Math.min(PAUSE_MS, PAUSES_MAX_MS / (hops - 1)) : 0;
  const duration = APPEAR_MS + hops * hopMs + (hops - 1) * pauseMs + FADE_MS;

  const at = ({ x, y }: FlightPoint) => `${x - birdWidth / 2}px ${y - birdHeight / 2}px`;
  const frames: Omit<FlightKeyframe, 'offset'>[] = [];
  const times: number[] = [];
  const add = (time: number, point: FlightPoint, opacity: number) => {
    times.push(time);
    frames.push({ translate: at(point), opacity, easing: 'ease-in-out' });
  };

  add(0, { x: stops[0].x, y: stops[0].y - 6 }, 0);
  let time = APPEAR_MS;
  add(time, stops[0], 1);
  stops.slice(1).forEach((stop, i) => {
    time += hopMs;
    add(time, stop, 1);
    if (i < hops - 1) {
      time += pauseMs;
      add(time, stop, 1);
    }
  });
  add(duration, stops[hops], 0);

  return {
    duration,
    keyframes: frames.map((frame, i) => ({ ...frame, offset: times[i] / duration })) as FlightKeyframe[],
  };
}

/**
 * A seagull ("Galeb") that flies along a trip's stops when the visitor opens them. Place it
 * next to the stop list, inside a positioned wrapper; it flies through the wrapper's elements
 * marked `data-flight-stop` (their centre, or just above them with `data-flight-stop="top"`,
 * which needs about 1.5rem of free space above the stops).
 * Decorative: screen readers skip it, clicks pass through, and reduce-motion visitors never see it.
 */
@Component({
  selector: 'app-route-flight',
  imports: [SeagullComponent],
  template: `@if (flying()) {<app-seagull #bird class="route-flight-bird" />}`,
  styleUrl: './route-flight.component.css',
  host: { 'aria-hidden': 'true' },
})
export class RouteFlightComponent {
  private host = inject<ElementRef<HTMLElement>>(ElementRef);
  private injector = inject(Injector);
  private bird = viewChild('bird', { read: ElementRef<HTMLElement> });

  readonly flying = signal(false);

  constructor() {
    // Runs only in the browser, once the stops are laid out
    afterNextRender(() => {
      if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
      const stops = this.stopPoints();
      // One stop has no route to fly; stops all in one spot are not laid out (a hidden
      // layout, like the phone cards on desktop), so there is nothing to see either
      if (new Set(stops.map(({ x, y }) => `${x},${y}`)).size < 2) return;
      this.flying.set(true);
      afterNextRender(() => this.fly(stops), { injector: this.injector });
    });
  }

  private stopPoints(): FlightPoint[] {
    const host = this.host.nativeElement;
    const origin = host.getBoundingClientRect();
    const stops = host.parentElement?.querySelectorAll<HTMLElement>('[data-flight-stop]') ?? [];
    return [...stops].map(stop => {
      const box = stop.getBoundingClientRect();
      const y = stop.dataset['flightStop'] === 'top' ? box.top - TOP_LIFT_PX : box.top + box.height / 2;
      return { x: box.left + box.width / 2 - origin.left, y: y - origin.top };
    });
  }

  private fly(stops: FlightPoint[]): void {
    const bird = this.bird()?.nativeElement;
    const land = () => this.flying.set(false);
    if (!bird || typeof bird.animate !== 'function') {
      land();
      return;
    }
    const { keyframes, duration } = flightPath(stops, bird.offsetWidth, bird.offsetHeight);
    bird.animate(keyframes as unknown as Keyframe[], { duration, fill: 'forwards' }).finished.then(land, land);
  }
}
