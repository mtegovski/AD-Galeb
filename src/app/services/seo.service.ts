import { DOCUMENT } from '@angular/common';
import { inject, Injectable, LOCALE_ID } from '@angular/core';
import { Meta, Title } from '@angular/platform-browser';
import { ActivatedRouteSnapshot, NavigationEnd, Router } from '@angular/router';
import { filter } from 'rxjs';
import { Locale } from '../utils/languages.util';

const SITE_ORIGIN = 'https://galeb.mk';
const LOCALES: Locale[] = ['mk', 'en', 'sr'];
const DEFAULT_LOCALE: Locale = 'mk';
const OG_LOCALES: Record<Locale, string> = { mk: 'mk_MK', en: 'en_GB', sr: 'sr_RS' };

/** Route data read by this service: `description` for the page, `noindex` to keep it out of search results */
export interface SeoRouteData {
  description?: string;
  noindex?: boolean;
}

/**
 * Keeps each page's search and link-preview tags in step with the page: description,
 * canonical URL, the same page in the other languages, and Open Graph / Twitter tags.
 * Runs during prerendering too, so the static HTML of every page carries its own tags.
 */
@Injectable({ providedIn: 'root' })
export class SeoService {
  private readonly router = inject(Router);
  private readonly meta = inject(Meta);
  private readonly title = inject(Title);
  private readonly document = inject(DOCUMENT);
  private readonly locale = inject(LOCALE_ID) as Locale;

  init(): void {
    this.router.events
      .pipe(filter((event): event is NavigationEnd => event instanceof NavigationEnd))
      .subscribe(event => this.update(event.urlAfterRedirects));
  }

  private update(url: string): void {
    const page = deepestChild(this.router.routerState.snapshot.root);
    const data = page.data as SeoRouteData;
    // The route's own title: the document title is updated only after NavigationEnd
    const title = page.title ?? this.title.getTitle();
    const description = data.description ?? '';

    this.setMeta('name', 'description', description);
    this.setMeta('property', 'og:title', title);
    this.setMeta('property', 'og:description', description);
    this.setMeta('property', 'og:locale', OG_LOCALES[this.locale]);
    this.setMeta('name', 'twitter:title', title);
    this.setMeta('name', 'twitter:description', description);
    this.setMeta('name', 'robots', data.noindex ? 'noindex' : 'index, follow');

    // A page that does not exist has no canonical address and no translations
    if (data.noindex) {
      this.setMeta('property', 'og:url', '');
      this.setLinks([]);
      return;
    }

    // Query parameters (a chosen route on /trips) and fragments are left out: they show the same page
    const path = url.split(/[?#]/)[0].replace(/^\/+/, '');
    const pageUrl = (locale: Locale) => `${SITE_ORIGIN}/${locale}/${path}`;

    this.setMeta('property', 'og:url', pageUrl(this.locale));
    this.setLinks([
      { rel: 'canonical', href: pageUrl(this.locale) },
      ...LOCALES.map(locale => ({ rel: 'alternate', hreflang: locale, href: pageUrl(locale) })),
      { rel: 'alternate', hreflang: 'x-default', href: pageUrl(DEFAULT_LOCALE) },
    ]);
  }

  private setMeta(attr: 'name' | 'property', key: string, content: string): void {
    const selector = `${attr}="${key}"`;
    if (content) {
      this.meta.updateTag({ [attr]: key, content }, selector);
    } else {
      this.meta.removeTag(selector);
    }
  }

  /** Replaces the canonical and language links this service added for the previous page */
  private setLinks(links: { rel: string; href: string; hreflang?: string }[]): void {
    const head = this.document.head;
    head.querySelectorAll('link[data-seo]').forEach(link => link.remove());

    for (const { rel, href, hreflang } of links) {
      const link = this.document.createElement('link');
      link.setAttribute('rel', rel);
      if (hreflang) link.setAttribute('hreflang', hreflang);
      link.setAttribute('href', href);
      link.setAttribute('data-seo', '');
      head.appendChild(link);
    }
  }
}

function deepestChild(route: ActivatedRouteSnapshot): ActivatedRouteSnapshot {
  return route.firstChild ? deepestChild(route.firstChild) : route;
}
