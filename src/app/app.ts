import {afterNextRender, Component, ElementRef, inject, viewChild} from '@angular/core';
import {RouterOutlet} from '@angular/router';
import { SiteFooterComponent } from './components/site-footer/site-footer.component';
import { SiteHeaderComponent } from './components/site-header/site-header.component';
import { ConsentBarComponent } from './components/consent-bar/consent-bar.component';
import { SeoService } from './services/seo.service';
import { AnalyticsService } from './services/analytics.service';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, SiteFooterComponent, SiteHeaderComponent, ConsentBarComponent],
  templateUrl: './app.html',
  styleUrl: './app.css'
})
export class App {
  private main = viewChild.required<ElementRef<HTMLElement>>('main');

  constructor() {
    inject(SeoService).init();
    // Analytics and the consent bar exist only in the browser, never in the prerendered HTML
    const analytics = inject(AnalyticsService);
    afterNextRender(() => analytics.init());
  }

  /**
   * The skip link moves focus to the page content instead of following its href,
   * which would resolve against the locale base href (/mk/) and leave the page.
   */
  skipToMain(event: Event): void {
    event.preventDefault();
    this.main().nativeElement.focus();
  }
}
