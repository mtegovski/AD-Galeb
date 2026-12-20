import { DOCUMENT, NgOptimizedImage } from '@angular/common';
import { afterNextRender, Component, ElementRef, HostListener, inject, Injector, LOCALE_ID, signal, viewChild } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { Locale } from '../../utils/languages.util';
import { TicketService } from '../../services/ticket.service';
import { ThemeService } from '../../services/theme.service';
import { AnalyticsService, BookingSource } from '../../services/analytics.service';
import { SeagullService } from '../../services/seagull.service';
import { trapTabKey } from '../../utils/focus-trap.util';

interface LocaleOption {
  code: Locale;
  label: string;
  name: string;
  flagSrc: string;
}

@Component({
  selector: 'app-site-header',
  imports: [NgOptimizedImage, RouterLink, RouterLinkActive],
  templateUrl: './site-header.component.html',
})
export class SiteHeaderComponent {
  private analytics = inject(AnalyticsService);
  /** Each language is a separate build, so the build's locale is the page's language */
  readonly currentLocale = inject(LOCALE_ID) as Locale;
  readonly bookingUrl = inject(TicketService).homeUrl(this.currentLocale);
  theme = inject(ThemeService);
  readonly seagulls = inject(SeagullService);
  private document = inject(DOCUMENT);
  private injector = inject(Injector);

  isMobileMenuOpen = signal(false);
  isLanguageMenuOpen = signal(false);
  private languageMenu = viewChild<ElementRef<HTMLElement>>('languageMenu');
  private menuButton = viewChild.required<ElementRef<HTMLButtonElement>>('menuButton');
  private menuPanel = viewChild.required<ElementRef<HTMLElement>>('menuPanel');
  private menuCloseButton = viewChild.required<ElementRef<HTMLButtonElement>>('menuCloseButton');
  /** The header gets slimmer once the page is scrolled */
  isScrolled = signal(false);

  readonly locales: LocaleOption[] = [
    { code: 'mk', label: 'MK', name: 'Македонски', flagSrc: 'assets/mk_flag.svg' },
    { code: 'en', label: 'EN', name: 'English', flagSrc: 'assets/en_flag.svg' },
    { code: 'sr', label: 'SR', name: 'Српски', flagSrc: 'assets/sr_flag.svg' },
  ];

  get currentLocaleOption(): LocaleOption {
    return this.locales.find(locale => locale.code === this.currentLocale) ?? this.locales[0];
  }

  @HostListener('window:scroll')
  onScroll(): void {
    this.isScrolled.set(window.scrollY > 10);
  }

  @HostListener('document:keydown', ['$event'])
  onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      this.isLanguageMenuOpen.set(false);
      if (this.isMobileMenuOpen()) {
        this.closeMobileMenu(true);
      }
    } else if (event.key === 'Tab' && this.isMobileMenuOpen()) {
      trapTabKey(event, this.menuPanel().nativeElement);
    }
  }

  /** Closes the language dropdown when clicking anywhere outside of it */
  @HostListener('document:click', ['$event'])
  onDocumentClick(event: MouseEvent): void {
    if (!this.languageMenu()?.nativeElement.contains(event.target as Node)) {
      this.isLanguageMenuOpen.set(false);
    }
  }

  toggleLanguageMenu(): void {
    this.isLanguageMenuOpen.update(open => !open);
  }

  openMobileMenu(): void {
    this.isMobileMenuOpen.set(true);
    // Keep the page behind the menu panel from scrolling
    this.document.body.style.overflow = 'hidden';
    // Move focus into the panel once it is rendered (it is inert while closed)
    afterNextRender(() => this.menuCloseButton().nativeElement.focus(), {injector: this.injector});
  }

  /**
   * @param restoreFocus return focus to the menu button - when the menu is dismissed
   * (Escape, close button, tap outside), not when a link in it navigates away
   */
  closeMobileMenu(restoreFocus = false): void {
    if (!this.isMobileMenuOpen()) return;
    this.isMobileMenuOpen.set(false);
    this.document.body.style.overflow = '';
    if (restoreFocus) {
      this.menuButton().nativeElement.focus();
    }
  }

  switchLocale(next: Locale): void {
    if (next === this.currentLocale) return;

    const { pathname, search, hash, origin } = location;
    const parts = pathname.split('/').filter(Boolean);

    // Replace or prepend locale folder
    if (parts[0] === 'mk' || parts[0] === 'en' || parts[0] === 'sr') {
      parts[0] = next;
    } else {
      parts.unshift(next);
    }

    const rest = parts.slice(1).join('/'); // everything after locale
    const target =
      rest.length === 0
        ? `/${next}/`                 // IMPORTANT: trailing slash at locale root
        : `/${next}/${rest}`;

    location.href = `${origin}${target}${search ?? ''}${hash ?? ''}`;
  }

  trackBooking(source: BookingSource): void {
    this.analytics.trackBooking(source);
  }
}
