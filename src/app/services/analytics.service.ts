import { DOCUMENT, isPlatformBrowser } from '@angular/common';
import { inject, Injectable, PLATFORM_ID, signal } from '@angular/core';
import { NavigationEnd, Router } from '@angular/router';
import { filter } from 'rxjs';

/** Same key as the inline script in index.html, which sets Google's consent default before GA loads */
const CONSENT_KEY = 'galeb.analyticsConsent';

export type ConsentChoice = 'granted' | 'denied';

/** Where on the site a booking link was used */
export type BookingSource = 'header' | 'mobile_menu' | 'hero' | 'timetable';

declare global {
  interface Window {
    gtag?: (...args: unknown[]) => void;
  }
}

/**
 * Google Analytics, behind Consent Mode: until the visitor accepts in the consent bar,
 * GA sets no cookies and sends only cookieless pings. Does nothing during prerendering.
 */
@Injectable({ providedIn: 'root' })
export class AnalyticsService {
  private readonly router = inject(Router);
  private readonly document = inject(DOCUMENT);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));

  /** The visitor's choice in this browser, or null while they have not chosen */
  readonly consent = signal<ConsentChoice | null>(this.loadConsent());
  readonly isConsentBarOpen = signal(false);
  /** Counts openings from "Cookie settings", so the bar can move focus into itself */
  readonly consentBarRequests = signal(0);

  /** Call once, in the browser, after the first render (see App) */
  init(): void {
    if (!this.isBrowser) return;

    this.isConsentBarOpen.set(this.consent() === null);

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

  private loadConsent(): ConsentChoice | null {
    if (!this.isBrowser) return null;
    try {
      const saved = localStorage.getItem(CONSENT_KEY);
      return saved === 'granted' || saved === 'denied' ? saved : null;
    } catch {
      return null;
    }
  }

  /** Withdrawing consent also clears the cookies GA already set (_ga, _ga_<id>) */
  private removeAnalyticsCookies(): void {
    const host = this.document.location.hostname;
    const domains = ['', host, `.${host.replace(/^www\./, '')}`];
    for (const cookie of this.document.cookie.split(';')) {
      const name = cookie.split('=')[0].trim();
      if (!name.startsWith('_ga')) continue;
      for (const domain of domains) {
        this.document.cookie =
          `${name}=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/${domain ? `; domain=${domain}` : ''}`;
      }
    }
  }
}
