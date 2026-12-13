import { Route, TripOption } from '../components/trip-selector/trip-selector.models';
import { toMinutes } from './trip-selector.util';

/**
 * The booking API's rules, mirrored so the site can offer sensible choices before asking it.
 * The API still decides (its `closedReason`); keep these in step with backend application.yml.
 */
export const BOOKING_RULES = {
  /** Sales for a departure close this long before it leaves (sales-cutoff) */
  cutoffMinutes: 60,
  /** Departures can be booked this many days ahead (booking-window-days) */
  windowDays: 60,
  maxPassengers: 9,
} as const;

/**
 * Whether the trip is sold by the site's own checkout: intercity departures whose route starts
 * in Ohrid, boarding at that first stop. Everything else is sold at the counter or on the bus.
 */
export function canBookOnline(trip: TripOption, routes: Route[], mode: 'intercity' | 'local'): boolean {
  if (mode !== 'intercity' || trip.segmentStopIndices.fromIndex !== 0) return false;
  const route = routes.find(r => r.id === trip.routeId);
  return route?.stops[0]?.cityId === 'OHR';
}

/** Today's date in North Macedonia plus `addDays`, as yyyy-MM-dd */
export function skopjeDate(addDays = 0, now: Date = new Date()): string {
  const parts = new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Europe/Skopje',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).formatToParts(now);
  const part = (type: string) => Number(parts.find(p => p.type === type)?.value);
  const date = new Date(Date.UTC(part('year'), part('month') - 1, part('day') + addDays));
  return date.toISOString().slice(0, 10);
}

/** Minutes since midnight in North Macedonia */
export function skopjeMinutes(now: Date = new Date()): number {
  return toMinutes(new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Europe/Skopje',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).format(now));
}

/**
 * The dates the date picker offers for a departure at `departureTime`: from today (tomorrow once
 * today's sales have closed) to the end of the booking window.
 */
export function bookableDates(departureTime: string, now: Date = new Date()): { min: string; max: string } {
  const todayClosed = skopjeMinutes(now) > toMinutes(departureTime) - BOOKING_RULES.cutoffMinutes;
  return {
    min: skopjeDate(todayClosed ? 1 : 0, now),
    max: skopjeDate(BOOKING_RULES.windowDays, now),
  };
}

/** Whether `value` is a real yyyy-MM-dd date */
export function isIsoDate(value: string | null): value is string {
  if (!value || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const date = new Date(`${value}T00:00:00Z`);
  return !Number.isNaN(date.getTime()) && date.toISOString().startsWith(value);
}
