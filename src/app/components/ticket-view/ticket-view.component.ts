import { Component, inject, LOCALE_ID, PLATFORM_ID, signal } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { apiErrorOf, BookingService } from '../../services/booking.service';
import { TicketView } from '../../services/booking.models';
import { Locale } from '../../utils/languages.util';
import { translateCity } from '../../utils/trip-selector.util';
import { fareLabel, formatMoney, formatTravelDate, OFFICE_PHONE, typeLabel } from '../booking-checkout/booking-messages';

/**
 * /ticket?t=…: one ticket, shown on a phone to the driver, who scans its QR code. The link is in
 * the ticket email; the token is the ticket, so the page is never indexed.
 */
@Component({
  selector: 'ticket-view',
  imports: [RouterLink],
  templateUrl: './ticket-view.component.html',
  host: { ngSkipHydration: 'true' },
})
export class TicketViewComponent {
  private readonly booking = inject(BookingService);

  readonly locale = inject(LOCALE_ID) as Locale;
  readonly phone = OFFICE_PHONE;
  readonly ticket = signal<TicketView | null>(null);
  readonly state = signal<'loading' | 'ready' | 'notFound' | 'error'>('loading');

  private readonly token = inject(ActivatedRoute).snapshot.queryParamMap.get('t') ?? '';

  constructor() {
    if (!this.token) {
      this.state.set('notFound');
      return;
    }
    if (!isPlatformBrowser(inject(PLATFORM_ID))) return;
    this.load();
  }

  load(): void {
    this.state.set('loading');
    this.booking.ticket(this.token).subscribe({
      next: ticket => {
        this.ticket.set(ticket);
        this.state.set('ready');
      },
      error: error => this.state.set(apiErrorOf(error).error === 'TICKET_NOT_FOUND' ? 'notFound' : 'error'),
    });
  }

  city(id: string): string {
    return translateCity(id, this.locale);
  }

  typeLabel = typeLabel;
  fareLabel = fareLabel;

  money(amount: number): string {
    return formatMoney(this.locale, amount);
  }

  formatDate(date: string): string {
    return formatTravelDate(this.locale, date);
  }
}
