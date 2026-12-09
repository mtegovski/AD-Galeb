import {bookableDates, canBookOnline, isIsoDate, skopjeDate} from './booking-eligibility.util';
import {buildTripOptions} from './trip-selector.util';
import {ROUTES, RUNS} from '../data/trip-selector.data';

const trips = (fromCityId: string, toCityId: string) =>
  buildTripOptions({fromCityId, toCityId, routes: ROUTES, runs: RUNS});

describe('canBookOnline', () => {
  it('sells departures that start in Ohrid, including Skopje via Bitola', () => {
    const fromOhrid = trips('OHR', 'SKP');
    expect(fromOhrid.length).toBeGreaterThan(0);
    expect(fromOhrid.every(trip => canBookOnline(trip, ROUTES, 'intercity'))).toBe(true);
  });

  it('leaves trips that start elsewhere, or board after the first stop, to Obilet', () => {
    expect(trips('BEG', 'OHR').some(trip => canBookOnline(trip, ROUTES, 'intercity'))).toBe(false);
    expect(trips('KIC', 'SKP').some(trip => canBookOnline(trip, ROUTES, 'intercity'))).toBe(false);
  });

  it('never sells local routes', () => {
    const [trip] = trips('OHR', 'SKP');
    expect(canBookOnline(trip, ROUTES, 'local')).toBe(false);
  });
});

describe('booking dates', () => {
  // 2026-12-20 16:30 in Skopje (UTC+1)
  const afternoon = new Date('2026-12-20T15:30:00Z');

  it('counts days in Skopje time, not the browser clock', () => {
    // 23:30 UTC on the 20th is already the 21st in Skopje
    expect(skopjeDate(0, new Date('2026-12-20T23:30:00Z'))).toBe('2026-12-21');
    expect(skopjeDate(60, afternoon)).toBe('2027-02-18');
  });

  it('starts tomorrow once today\'s sales have closed, an hour before departure', () => {
    expect(bookableDates('17:45', afternoon).min).toBe('2026-12-20');
    expect(bookableDates('17:15', afternoon).min).toBe('2026-12-21');
    expect(bookableDates('05:30', afternoon)).toEqual({min: '2026-12-21', max: '2027-02-18'});
  });

  it('accepts only real dates', () => {
    expect(isIsoDate('2026-12-20')).toBe(true);
    expect(isIsoDate('2026-02-30')).toBe(false);
    expect(isIsoDate('20.12.2026')).toBe(false);
    expect(isIsoDate(null)).toBe(false);
  });
});
