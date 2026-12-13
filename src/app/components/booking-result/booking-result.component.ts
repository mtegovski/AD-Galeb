import {
  afterNextRender,
  Component,
  computed,
  DestroyRef,
  ElementRef,
  inject,
  Injector,
  LOCALE_ID,
  PLATFORM_ID,
  signal,
  viewChild,
} from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { apiErrorOf, BookingService } from '../../services/booking.service';
import { FareType, OrderView, PassengerType } from '../../services/booking.models';
import { AnalyticsService } from '../../services/analytics.service';
import { Locale } from '../../utils/languages.util';
import { translateCity } from '../../utils/trip-selector.util';
import {
  fareLabel,
  formatDeadline,
  formatMoney,
  formatTravelDate,
  OFFICE_PHONE,
  ResultState,
  resultStateOf,
  typeLabel,
} from '../booking-checkout/booking-messages';

/** Checks again after these pauses (ms) while the bank's answer is awaited: about 2 minutes in all */
const POLL_DELAYS = [1000, 2000, 2000, 3000, 3000, 5000, 5000, 8000, 8000, 10000, 10000, 15000, 15000, 15000, 20000];

/**
 * /book/result?order=…: where the bank sends the customer back. Shows the order's state and,
 * once issued, its tickets. The ticket email links here too. `?error=payment` (no order) is the
 * API's answer when it couldn't read the bank's return.
 */
@Component({
  selector: 'booking-result',
  imports: [RouterLink],
  templateUrl: './booking-result.component.html',
  host: { ngSkipHydration: 'true' },
})
export class BookingResultComponent {
  private readonly booking = inject(BookingService);
  private readonly analytics = inject(AnalyticsService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));

  readonly locale = inject(LOCALE_ID) as Locale;
  readonly phone = OFFICE_PHONE;

  private readonly params = inject(ActivatedRoute).snapshot.queryParamMap;
  readonly orderId = this.params.get('order') ?? '';

  readonly order = signal<OrderView | null>(null);
  /** 'loading' until the first answer; 'notFound' for an unknown order; 'error' when the API can't be reached */
  readonly state = signal<ResultState | 'loading' | 'notFound' | 'error' | 'paymentError'>('loading');
  readonly resend = signal<'idle' | 'sending' | 'sent' | 'limit' | 'failed'>('idle');
  /** Cancelling the booking: asked, then confirmed in a second step */
  readonly cancelStep = signal<'idle' | 'confirm' | 'sending' | 'failed'>('idle');

  private readonly injector = inject(Injector);
  private readonly statusSection = viewChild<ElementRef<HTMLElement>>('statusSection');
  private readonly cancelConfirm = viewChild<ElementRef<HTMLElement>>('cancelConfirm');
  private readonly cancelButton = viewChild<ElementRef<HTMLElement>>('cancelButton');

  readonly toName = computed(() => {
    const order = this.order();
    return order ? translateCity(order.to, this.locale) : '';
  });
  readonly fromName = translateCity('OHR', this.locale);

  /** "Try again": the same departure, back at the checkout */
  readonly retryParams = computed(() => {
    const order = this.order();
    return order ? { run: order.run, to: order.to, date: order.date } : null;
  });

  private timer?: ReturnType<typeof setTimeout>;

  constructor() {
    if (!this.orderId) {
      this.state.set(this.params.get('error') ? 'paymentError' : 'notFound');
      return;
    }
    if (!this.isBrowser) return;
    this.destroyRef.onDestroy(() => clearTimeout(this.timer));
    this.check(0);
  }

  private check(attempt: number): void {
    this.booking.order(this.orderId).subscribe({
      next: order => {
        this.order.set(order);
        const state = resultStateOf(order.status, order.departureCancelled);
        if (state === 'waiting') {
          if (attempt < POLL_DELAYS.length) {
            this.state.set('waiting');
            this.timer = setTimeout(() => this.check(attempt + 1), POLL_DELAYS[attempt]);
          } else {
            this.state.set('unclear');
          }
          return;
        }
        this.state.set(state);
        if (state === 'issued') {
          this.analytics.purchase(this.orderId);
          // The email may still be on its way: look once more for its status
          if (order.emailStatus === 'QUEUED' && attempt < POLL_DELAYS.length) {
            this.timer = setTimeout(() => this.check(attempt + 1), POLL_DELAYS[attempt]);
          }
        }
      },
      error: error => {
        const code = apiErrorOf(error).error;
        if (code === 'ORDER_NOT_FOUND' || code === 'NOT_FOUND') {
          this.state.set('notFound');
        } else if (attempt < 3) {
          // A dropped connection on a phone: try a few times before saying so
          this.timer = setTimeout(() => this.check(attempt + 1), 3000);
        } else if (!this.order()) {
          this.state.set('error');
        }
      },
    });
  }

  resendEmail(): void {
    if (this.resend() === 'sending') return;
    this.resend.set('sending');
    this.booking.resend(this.orderId).subscribe({
      next: () => this.resend.set('sent'),
      error: error => this.resend.set(apiErrorOf(error).error === 'RESEND_LIMIT' ? 'limit' : 'failed'),
    });
  }

  /** First step: show what cancelling means, and move to it */
  askCancel(): void {
    this.cancelStep.set('confirm');
    afterNextRender(() => this.cancelConfirm()?.nativeElement.focus(), { injector: this.injector });
  }

  keepBooking(): void {
    this.cancelStep.set('idle');
    afterNextRender(() => this.cancelButton()?.nativeElement.focus(), { injector: this.injector });
  }

  confirmCancel(): void {
    if (this.cancelStep() === 'sending') return;
    this.cancelStep.set('sending');
    this.booking.cancel(this.orderId).subscribe({
      next: () => this.reloadAfterCancel(),
      error: error => {
        const code = apiErrorOf(error).error;
        // Too late, a ticket used, the departure cancelled or cancelling switched off meanwhile: the page shows what's true now
        if (['CANCEL_DEADLINE_PASSED', 'TICKET_USED', 'DEPARTURE_CANCELLED', 'WRONG_STATUS', 'CANCEL_NOT_OFFERED']
          .includes(code ?? '')) {
          this.reloadAfterCancel();
        } else {
          this.cancelStep.set('failed');
        }
      },
    });
  }

  /** The order as it is now; the status at the top says what happened, so focus goes there */
  private reloadAfterCancel(): void {
    clearTimeout(this.timer);
    this.booking.order(this.orderId).subscribe({
      next: order => {
        this.order.set(order);
        this.state.set(resultStateOf(order.status, order.departureCancelled));
        this.cancelStep.set('idle');
        afterNextRender(() => this.statusSection()?.nativeElement.focus(), { injector: this.injector });
      },
      error: () => this.cancelStep.set('failed'),
    });
  }

  deadline(instant: string): string {
    return formatDeadline(this.locale, instant);
  }

  typeLabel(type: PassengerType): string {
    return typeLabel(type);
  }

  fareLabel(fare: FareType): string {
    return fareLabel(fare);
  }

  money(amount: number): string {
    return formatMoney(this.locale, amount);
  }

  formatDate(date: string): string {
    return formatTravelDate(this.locale, date);
  }

  /** The ticket's own page on this site, in this language (the API's link is in the order's language) */
  ticketLink(viewUrl: string): { path: string; token: string } | null {
    try {
      const token = new URL(viewUrl).searchParams.get('t');
      return token ? { path: '/ticket', token } : null;
    } catch {
      return null;
    }
  }
}
