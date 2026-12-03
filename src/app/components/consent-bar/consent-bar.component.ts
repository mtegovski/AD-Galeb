import { DOCUMENT } from '@angular/common';
import {
  afterRenderEffect,
  Component,
  effect,
  ElementRef,
  inject,
  untracked,
  viewChild,
} from '@angular/core';
import { AnalyticsService, ConsentChoice } from '../../services/analytics.service';

/**
 * Asks once whether Google Analytics may set cookies. Accepting and declining are equally
 * easy, and the choice can be changed later from "Cookie settings" in the footer.
 * It does not block the page: the page keeps room below its content while the bar is open,
 * so the bar never covers the last links or the control that has keyboard focus.
 */
@Component({
  selector: 'app-consent-bar',
  templateUrl: './consent-bar.component.html',
})
export class ConsentBarComponent {
  protected readonly analytics = inject(AnalyticsService);
  private readonly document = inject(DOCUMENT);
  private readonly bar = viewChild<ElementRef<HTMLElement>>('bar');
  private readonly acceptButton = viewChild<ElementRef<HTMLButtonElement>>('acceptButton');
  /** The "Cookie settings" link that reopened the bar; focus goes back there after a choice */
  private openedFrom: HTMLElement | null = null;

  constructor() {
    // Reserve the bar's height at the bottom of the page while it is open
    afterRenderEffect(() => {
      const height = this.bar()?.nativeElement.offsetHeight ?? 0;
      const space = height ? `${height + 24}px` : '';
      this.document.documentElement.style.scrollPaddingBottom = space;
      this.document.body.style.paddingBottom = space;
    });

    // Reopened from "Cookie settings": move focus into the bar
    effect(() => {
      if (this.analytics.consentBarRequests() === 0) return;
      untracked(() => {
        this.openedFrom = this.document.activeElement as HTMLElement | null;
        setTimeout(() => this.acceptButton()?.nativeElement.focus());
      });
    });
  }

  choose(choice: ConsentChoice): void {
    this.analytics.setConsent(choice);
    this.openedFrom?.focus();
    this.openedFrom = null;
  }
}
