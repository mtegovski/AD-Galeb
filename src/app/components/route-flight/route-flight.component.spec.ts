import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FlightKeyframe, flightPath, RouteFlightComponent } from './route-flight.component';

/** A stop list like the timetable's: stops marked for the flight, the flight beside them */
@Component({
  imports: [RouteFlightComponent],
  template: `
    <div class="wrapper">
      <ol>
        @for (stop of stops; track $index) {
          <li><span data-flight-stop></span></li>
        }
      </ol>
      <app-route-flight />
    </div>
  `,
})
class StopListHost {
  stops = [1, 2, 3];
}

const realRect = Element.prototype.getBoundingClientRect;

/** jsdom lays nothing out: put the flight at (100, 200) and the stops 40px apart below it */
function layOutStops() {
  Element.prototype.getBoundingClientRect = function (this: Element) {
    const box = (left: number, top: number) => ({ left, top, width: 10, height: 10 }) as DOMRect;
    if (this.tagName === 'APP-ROUTE-FLIGHT') return box(100, 200);
    if (this.hasAttribute('data-flight-stop')) {
      const index = [...this.ownerDocument.querySelectorAll('[data-flight-stop]')].indexOf(this);
      return box(100, 200 + index * 40);
    }
    return realRect.call(this);
  };
}

async function render(stopCount: number) {
  TestBed.configureTestingModule({ imports: [StopListHost] });
  const fixture = TestBed.createComponent(StopListHost);
  fixture.componentInstance.stops = Array.from({ length: stopCount }, (_, i) => i);
  await fixture.whenStable();
  return { fixture, page: fixture.nativeElement as HTMLElement };
}

describe('flightPath', () => {
  const stops = [{ x: 0, y: 0 }, { x: 0, y: 40 }, { x: 0, y: 80 }];

  it('appears at the first stop, visits every stop, and fades out at the last', () => {
    const { keyframes } = flightPath(stops, 20, 10);

    expect(keyframes[0]).toMatchObject({ offset: 0, opacity: 0 });
    expect(keyframes.at(-1)).toMatchObject({ offset: 1, opacity: 0, translate: '-10px 75px' });
    for (const y of [-5, 35, 75]) {
      expect(keyframes.some(frame => frame.translate === `-10px ${y}px` && frame.opacity === 1)).toBe(true);
    }
  });

  it('keeps its keyframes in order', () => {
    const offsets = flightPath(stops, 20, 10).keyframes.map(frame => frame.offset as number);

    expect(offsets).toEqual([...offsets].sort((a, b) => a - b));
  });

  it('stays short however many stops there are', () => {
    const manyStops = Array.from({ length: 30 }, (_, i) => ({ x: 0, y: i * 40 }));

    expect(flightPath(manyStops, 20, 10).duration).toBeLessThanOrEqual(4000);
  });

  it('takes its time between stops, so the bird is easy to follow', () => {
    // A 14-stop intercity route, the longest on the timetable
    const longRoute = Array.from({ length: 14 }, (_, i) => ({ x: 0, y: i * 40 }));
    const { keyframes, duration } = flightPath(longRoute, 20, 10);
    const firstHop = (keyframes[2].offset - keyframes[1].offset) * duration;

    expect(firstHop).toBeGreaterThanOrEqual(220);
  });
});

describe('RouteFlightComponent', () => {
  const realMatchMedia = window.matchMedia;
  let animate: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    layOutStops();
    animate = vi.fn(() => ({ finished: Promise.resolve() }));
    HTMLElement.prototype.animate = animate as unknown as HTMLElement['animate'];
  });

  afterEach(() => {
    window.matchMedia = realMatchMedia;
    Element.prototype.getBoundingClientRect = realRect;
    delete (HTMLElement.prototype as Partial<HTMLElement>).animate;
  });

  it('flies a hidden-from-screen-readers seagull through the stops, then lands', async () => {
    const { fixture, page } = await render(3);

    expect(animate).toHaveBeenCalledTimes(1);
    const keyframes = animate.mock.calls[0][0] as FlightKeyframe[];
    expect(keyframes.some(frame => frame.translate === '5px 85px')).toBe(true);
    expect(page.querySelector('app-route-flight')?.getAttribute('aria-hidden')).toBe('true');

    await fixture.whenStable();
    expect(page.querySelector('app-route-flight app-seagull')).toBeNull();
  });

  it('stays put when there is only one stop', async () => {
    const { page } = await render(1);

    expect(animate).not.toHaveBeenCalled();
    expect(page.querySelector('app-route-flight app-seagull')).toBeNull();
  });

  it('stays put when its stop list is hidden (nothing laid out)', async () => {
    Element.prototype.getBoundingClientRect = () => ({ left: 0, top: 0, width: 0, height: 0 }) as DOMRect;
    await render(3);

    expect(animate).not.toHaveBeenCalled();
  });

  it('stays put with reduced motion', async () => {
    window.matchMedia = ((query: string) =>
      ({ ...realMatchMedia(query), matches: query.includes('reduce') })) as typeof window.matchMedia;
    await render(3);

    expect(animate).not.toHaveBeenCalled();
  });
});
