import { DOCUMENT, isPlatformBrowser } from '@angular/common';
import { inject, Injectable, PLATFORM_ID } from '@angular/core';
import { NavigationEnd, Router } from '@angular/router';
import { filter } from 'rxjs';

/** Where on the site a booking link was used */
export type BookingSource = 'header' | 'mobile_menu' | 'hero' | 'timetable' | 'timetable_online' | 'checkout_fallback';

/**
 * The address without the ticket token (?t=) and the order id (?order=), which are keys to a
 * ticket and an order and must never reach Analytics (index.html does the same for the first page)
 */
export function withoutKeys(address: string): string {
  try {
    const url = new URL(address);
    url.searchParams.delete('t');
    url.searchParams.delete('order');
    return url.toString();
  } catch {
    return '';
  }
}

/** An order sent to the bank, waiting for its purchase event; kept in this browser until then */
const PENDING_PURCHASES_KEY = 'galeb.pendingPurchases';

/** One passenger's ticket, as a GA4 item */
export interface PurchaseLine {
  type: string;
  fare: string;
  price: number;
}

declare global {
  interface Window {
    gtag?: (...args: unknown[]) => void;
  }
}

/** Google Analytics page views and events. Does nothing during prerendering. */
@Injectable({ providedIn: 'root' })
export class AnalyticsService {
  private readonly router = inject(Router);
  private readonly document = inject(DOCUMENT);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));

  /** Call once, in the browser, after the first render (see App) */
  init(): void {
    if (!this.isBrowser) return;

    this.router.events.pipe(
      filter((event): event is NavigationEnd => event instanceof NavigationEnd),
      // The router numbers navigations from 1. The first one is the page the visitor landed
      // on, whose page view gtag('config') in index.html already sent
      filter(event => event.id > 1),
    ).subscribe(() => {
      // The full address keeps the language folder (/mk/, /en/, /sr/), so languages can be told apart
      // The route's own title: the document title is updated only after NavigationEnd
      let page = this.router.routerState.snapshot.root;
      while (page.firstChild) page = page.firstChild;
      this.gtag('event', 'page_view', {
        page_location: withoutKeys(this.document.location.href),
        page_title: page.title ?? this.document.title,
      });
    });
  }

  /** A visitor followed a link to book on Obilet */
  setConsent(choice: ConsentChoice): void {
    this.consent.set(choice);
    this.isConsentBarOpen.set(false);
    this.gtag('consent', 'update', { analytics_storage: choice });
    try {
      localStorage.setItem(CONSENT_KEY, choice);
    } catch {
      // Storage unavailable (private mode): the choice holds for this visit only
    }
    if (choice === 'denied') {
      this.removeAnalyticsCookies();
    }
  }

  /** Reopens the consent bar so the visitor can change their choice (footer "Cookie settings") */
  openConsentSettings(): void {
    this.isConsentBarOpen.set(true);
    this.consentBarRequests.update(n => n + 1);
  }

  /** A visitor followed a booking link: to Obilet, or to the site's own checkout (timetable_online) */
  trackBooking(source: BookingSource, trip?: { from: string; to: string; departure: string }): void {
    this.gtag('event', 'book_ticket_click', {
      source,
      ...(trip && { route: `${trip.from}-${trip.to}`, departure_time: trip.departure }),
    });
  }

  /**
   * The customer was sent to the bank to pay. Remembers the order in this browser, so its
   * purchase is counted once, by this browser, even if the result page is opened again later
   * (the ticket email links to it).
   */
  beginCheckout(orderId: string, amountMkd: number, trip: { from: string; to: string; departureTime: string },
                lines: PurchaseLine[]): void {
    const items = this.items(trip, lines);
    this.gtag('event', 'begin_checkout', { currency: 'MKD', value: amountMkd, items });
    const pending = this.pendingPurchases();
    pending[orderId] = { value: amountMkd, items };
    this.savePendingPurchases(pending);
  }

  /** The order's tickets were issued: counts the purchase if this browser started it and hasn't yet */
  purchase(orderId: string): void {
    const pending = this.pendingPurchases();
    const order = pending[orderId];
    if (!order) return;
    delete pending[orderId];
    this.savePendingPurchases(pending);
    this.gtag('event', 'purchase', { transaction_id: orderId, currency: 'MKD', value: order.value, items: order.items });
  }

  private items(trip: { from: string; to: string; departureTime: string }, lines: PurchaseLine[]) {
    return lines.map(line => ({
      item_id: `${trip.from}-${trip.to}-${line.type}-${line.fare}`,
      item_name: `${trip.from}-${trip.to}`,
      item_category: line.type,
      item_variant: line.fare,
      item_category2: trip.departureTime,
      price: line.price,
      quantity: 1,
    }));
  }

  private pendingPurchases(): Record<string, { value: number; items: unknown[] }> {
    if (!this.isBrowser) return {};
    try {
      const saved = JSON.parse(localStorage.getItem(PENDING_PURCHASES_KEY) ?? '{}');
      return saved && typeof saved === 'object' ? saved : {};
    } catch {
      return {};
    }
  }

  private savePendingPurchases(pending: Record<string, unknown>): void {
    if (!this.isBrowser) return;
    try {
      // Only the latest few: an abandoned payment never gets its purchase
      const recent = Object.entries(pending).slice(-10);
      localStorage.setItem(PENDING_PURCHASES_KEY, JSON.stringify(Object.fromEntries(recent)));
    } catch {
      // Storage unavailable: the purchase isn't counted
    }
  }

  private gtag(...args: unknown[]): void {
    if (this.isBrowser) {
      window.gtag?.(...args);
    }
  }
}
