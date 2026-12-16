import {buildTripOptions} from './trip-selector.util';
import {ROUTES, RUNS} from '../data/trip-selector.data';

const trips = (fromCityId: string, toCityId: string) =>
  buildTripOptions({fromCityId, toCityId, routes: ROUTES, runs: RUNS});

describe('buildTripOptions', () => {
  it('keeps the Belgrade bus via Bitola on its own timetable, not a mirror of the Ohrid one', () => {
    const departs = (from: string) =>
      trips(from, 'OHR').find(t => t.runId === 'R6-2130')!.departureTimeLocal;

    expect(departs('KAV')).toBe('07:15');
    expect(departs('PRI')).toBe('08:30');
    expect(departs('BIT')).toBe('09:30');
    expect(departs('RES')).toBe('10:15');
  });
});
