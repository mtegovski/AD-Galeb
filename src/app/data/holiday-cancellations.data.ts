import {CityId} from '../components/trip-selector/trip-selector.models';

export interface CancelledDeparture {
  /** Start, the city it goes through (when the route has a choice), and end */
  via: CityId[];
  time: string;
}

export interface CancelledDay {
  /** YYYY-MM-DD, in Macedonian time */
  date: string;
  departures: CancelledDeparture[];
}

/** Departures that do not run over New Year and Orthodox Christmas, from the company's printed notice */
export const HOLIDAY_CANCELLATIONS: CancelledDay[] = [
  {
    date: '2026-12-31',
    departures: [
      {via: ['OHR', 'BIT', 'BEG'], time: '15:30'},
      {via: ['OHR', 'KIC', 'BEG'], time: '17:45'},
      {via: ['OHR', 'KIC', 'SKP'], time: '19:00'},
    ],
  },
  {
    date: '2027-01-01',
    departures: [
      {via: ['OHR', 'KIC', 'SKP'], time: '05:30'},
      {via: ['OHR', 'KOC'], time: '06:00'},
      {via: ['OHR', 'BIT', 'SKP'], time: '10:00'},
      {via: ['SKP', 'BIT', 'OHR'], time: '06:00'},
      {via: ['SKP', 'KIC', 'OHR'], time: '08:00'},
      {via: ['SKP', 'KIC', 'OHR'], time: '10:00'},
      {via: ['SKP', 'BIT', 'OHR'], time: '16:30'},
    ],
  },
  {
    date: '2027-01-02',
    departures: [{via: ['OHR', 'BIT', 'SKP'], time: '10:00'}],
  },
  {
    date: '2027-01-06',
    departures: [
      {via: ['OHR', 'BIT', 'SKP'], time: '10:00'},
      {via: ['OHR', 'KIC', 'SKP'], time: '19:00'},
      {via: ['SKP', 'BIT', 'OHR'], time: '16:30'},
    ],
  },
  {
    date: '2027-01-07',
    departures: [
      {via: ['OHR', 'KIC', 'SKP'], time: '05:30'},
      {via: ['OHR', 'KOC'], time: '06:00'},
      {via: ['OHR', 'BIT', 'SKP'], time: '10:00'},
      {via: ['SKP', 'KIC', 'OHR'], time: '10:00'},
      {via: ['SKP', 'BIT', 'OHR'], time: '16:30'},
    ],
  },
];
