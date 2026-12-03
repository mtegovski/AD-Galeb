import { Injectable } from '@angular/core';
import { CityId } from '../components/trip-selector/trip-selector.models';
import { Locale } from '../utils/languages.util';
import { nowInSkopjeMinutes, toMinutes } from '../utils/trip-selector.util';

/**
 * Obilet's language versions: Macedonian is served under /en (Obilet has no English version),
 * Serbian at the root.
 */
const OBILET_BASE: Record<Locale, string> = {
  mk: 'https://galeb.obilet.mk/en',
  en: 'https://galeb.obilet.mk/en',
  sr: 'https://galeb.obilet.mk',
};

/**
 * Obilet's station IDs for our cities, as listed in the From / To fields on galeb.obilet.mk.
 * Štip and Kochani are not sold on Obilet, so their trips link to the Obilet home page.
 */
const OBILET_STATIONS: Partial<Record<CityId, number>> = {
  OHR: 7904,
  RES: 7907,
  BIT: 7896,
  PRI: 7906,
  VEL: 7911,
  KAV: 7899,
  KIC: 7900,
  GOS: 7897,
  TET: 7910,
  SKP: 7908,
  SKPBIT: 7908,
  KUM: 7901,
  VRA: 7912,
  LES: 7902,
  NIS: 7903,
  JAG: 7898,
  BEG: 7895,
};

/** Links to booking on Obilet, the company's official online ticket partner */
@Injectable({
  providedIn: 'root'
})
export class TicketService {
  /** Obilet's home page, in the visitor's language where Obilet has it */
  homeUrl(locale: Locale): string {
    return OBILET_BASE[locale] ?? OBILET_BASE.en;
  }

  /**
   * Obilet's search results for one departure: the route, on the next day the bus leaves
   * (today if it has not left yet, Skopje time, otherwise tomorrow).
   * Falls back to the home page for cities Obilet does not sell.
   */
  departureUrl(locale: Locale, from: CityId, to: CityId, departureTimeLocal: string): string {
    const origin = OBILET_STATIONS[from];
    const destination = OBILET_STATIONS[to];
    if (!origin || !destination) return this.homeUrl(locale);

    const leavesToday = toMinutes(departureTimeLocal) > nowInSkopjeMinutes();
    const date = skopjeDate(leavesToday ? 0 : 1);
    return `${this.homeUrl(locale)}/check-bus-ticket/${origin}-${destination}/${date}`;
  }
}

/** Today's date in North Macedonia plus `addDays`, as Obilet writes it in URLs: dd-MM-yyyy */
function skopjeDate(addDays: number): string {
  const parts = new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Europe/Skopje',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).formatToParts(new Date());
  const part = (type: string) => Number(parts.find(p => p.type === type)?.value);

  const date = new Date(Date.UTC(part('year'), part('month') - 1, part('day') + addDays));
  const dd = String(date.getUTCDate()).padStart(2, '0');
  const mm = String(date.getUTCMonth() + 1).padStart(2, '0');
  return `${dd}-${mm}-${date.getUTCFullYear()}`;
}
