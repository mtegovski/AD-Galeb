import { DOCUMENT, isPlatformBrowser } from '@angular/common';
import { inject, Injectable, PLATFORM_ID } from '@angular/core';
import { NavigationEnd, Router } from '@angular/router';
import { filter } from 'rxjs';

/** Where on the site a booking link was used */
export type BookingSource = 'header' | 'mobile_menu' | 'hero' | 'timetable';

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
        page_location: this.document.location.href,
        page_title: page.title ?? this.document.title,
      });
    });
  }

  /** A visitor followed a link to book on Obilet */
  trackBooking(source: BookingSource, trip?: { from: string; to: string; departure: string }): void {
    this.gtag('event', 'book_ticket_click', {
      source,
      ...(trip && { route: `${trip.from}-${trip.to}`, departure_time: trip.departure }),
    });
  }

  private gtag(...args: unknown[]): void {
    if (this.isBrowser) {
      window.gtag?.(...args);
    }
  }
}
