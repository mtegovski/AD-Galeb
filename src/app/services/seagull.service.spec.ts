import { TestBed } from '@angular/core/testing';
import { SeagullService } from './seagull.service';

const SEEN_KEY = 'galeb.seagullSeen';

describe('SeagullService', () => {
  const realMatchMedia = window.matchMedia;
  let service: SeagullService;

  function reduceMotion() {
    window.matchMedia = ((query: string) =>
      ({ ...realMatchMedia(query), matches: query.includes('reduce') })) as typeof window.matchMedia;
  }

  function tap(times: number, startMs: number, gapMs: number) {
    for (let i = 0; i < times; i++) service.tapLogo(startMs + i * gapMs);
  }

  beforeEach(() => {
    localStorage.clear();
    service = TestBed.inject(SeagullService);
  });

  afterEach(() => {
    window.matchMedia = realMatchMedia;
    vi.restoreAllMocks();
  });

  describe('first-visit greeting', () => {
    it('sends one seagull on the first visit and remembers it', () => {
      service.greetFirstVisit();

      expect(service.flight()).toBe('solo');
      expect(localStorage.getItem(SEEN_KEY)).toBe('1');
    });

    it('stays grounded on a repeat visit', () => {
      localStorage.setItem(SEEN_KEY, '1');
      service.greetFirstVisit();

      expect(service.flight()).toBeNull();
    });

    it('stays grounded with reduced motion', () => {
      reduceMotion();
      service.greetFirstVisit();

      expect(service.flight()).toBeNull();
      expect(localStorage.getItem(SEEN_KEY)).toBeNull();
    });

    it('stays grounded when storage is unavailable', () => {
      vi.spyOn(localStorage, 'getItem').mockImplementation(() => {
        throw new Error('blocked');
      });
      service.greetFirstVisit();

      expect(service.flight()).toBeNull();
    });
  });

  describe('home page greeting', () => {
    it('sends one seagull every time the home page opens, first visit or not', () => {
      localStorage.setItem(SEEN_KEY, '1');
      service.greetHome();
      expect(service.flight()).toBe('solo');

      service.land();
      service.greetHome();
      expect(service.flight()).toBe('solo');
    });

    it('flies even when storage is unavailable', () => {
      vi.spyOn(localStorage, 'getItem').mockImplementation(() => {
        throw new Error('blocked');
      });
      service.greetHome();

      expect(service.flight()).toBe('solo');
    });

    it('does not cut short a flock already in the air', () => {
      tap(5, 1000, 100);
      service.greetHome();

      expect(service.flight()).toBe('flock');
    });

    it('stays grounded with reduced motion', () => {
      reduceMotion();
      service.greetHome();

      expect(service.flight()).toBeNull();
    });
  });

  describe('logo taps', () => {
    it('five quick taps call the flock, even after the first-visit flight', () => {
      localStorage.setItem(SEEN_KEY, '1');
      tap(5, 1000, 300);

      expect(service.flight()).toBe('flock');
    });

    it('four taps are not enough', () => {
      tap(4, 1000, 300);

      expect(service.flight()).toBeNull();
    });

    it('slow taps do not add up', () => {
      tap(5, 1000, 900);

      expect(service.flight()).toBeNull();
    });

    it('the flock can be called again after it lands', () => {
      tap(5, 1000, 100);
      service.land();
      tap(5, 5000, 100);

      expect(service.flight()).toBe('flock');
    });

    it('no flock with reduced motion', () => {
      reduceMotion();
      tap(5, 1000, 100);

      expect(service.flight()).toBeNull();
    });
  });
});
