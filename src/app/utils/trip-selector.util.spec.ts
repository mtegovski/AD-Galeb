import {buildTripOptions} from './trip-selector.util';
import {ROUTES, RUNS} from '../data/trip-selector.data';

const trips = (fromCityId: string, toCityId: string) =>
  buildTripOptions({fromCityId, toCityId, routes: ROUTES, runs: RUNS});

describe('buildTripOptions', () => {
  it('finds the buses to Skopje via Bitola when searching Ohrid to Skopje', () => {
    const found = trips('OHR', 'SKP');

    // R5 (via Bitola) and R3 (direct) both reach Skopje at 21:30: different buses, both shown
    expect(found.map(t => t.runId)).toEqual(
      ['R1-0530', 'R9-1000', 'R1-1045', 'R1-1500', 'R5-1530', 'R3-1745', 'R1-1900'],
    );

    const viaBitola = found.find(t => t.runId === 'R9-1000')!;
    expect(viaBitola.toCityId).toBe('SKPBIT');
    expect(viaBitola.price.oneWayTicketMKD).toBe(1050);
    expect(found.find(t => t.runId === 'R1-0530')!.price.oneWayTicketMKD).toBe(950);
  });

  it('lists Skopje once on the routes via Bitola', () => {
    const toSkopje = trips('OHR', 'SKP').find(t => t.runId === 'R9-1000')!;
    const throughSkopje = trips('BEG', 'OHR').find(t => t.runId === 'R6-2130')!;

    expect(toSkopje.stops).toEqual(['OHR', 'RES', 'BIT', 'PRI', 'VEL', 'SKPBIT']);
    expect(toSkopje.intermediateStopsCount).toBe(4);
    expect(toSkopje.stopTimes.map(s => s.cityId)).toEqual(toSkopje.stops);
    expect(throughSkopje.stops.filter(id => id === 'SKP' || id === 'SKPBIT')).toHaveLength(1);
  });

  it('finds the buses via Bitola when searching Skopje to Ohrid', () => {
    const found = trips('SKP', 'OHR');

    expect(found.map(t => t.runId)).toEqual(expect.arrayContaining(['R6-2130', 'R10-1630']));
    const viaBitola = found.find(t => t.runId === 'R10-1630')!;
    expect(viaBitola.fromCityId).toBe('SKPBIT');
    expect(viaBitola.stops[0]).toBe('SKPBIT');
  });

  it('keeps the Belgrade bus via Bitola on its own timetable, not a mirror of the Ohrid one', () => {
    const departs = (from: string) =>
      trips(from, 'OHR').find(t => t.runId === 'R6-2130')!.departureTimeLocal;

    expect(departs('KAV')).toBe('07:15');
    expect(departs('PRI')).toBe('08:30');
    expect(departs('BIT')).toBe('09:30');
    expect(departs('RES')).toBe('10:15');
  });

  it('keeps every other search as it was', () => {
    expect(trips('OHR', 'BEG').map(t => t.runId)).toEqual(['R3-1745']);
    expect(trips('OHR', 'BIT').every(t => t.toCityId === 'BIT')).toBe(true);
  });
});
