import { DOCUMENT } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable, InjectionToken } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import {
  ApiErrorBody,
  BookingOptions,
  CreatedOrder,
  CreateOrderRequest,
  GatewayForm,
  OrderView,
  TicketView,
} from './booking.models';

/** The booking API's address: https://api.galeb.mk, or the local API in development */
export const API_BASE_URL = new InjectionToken<string>('API_BASE_URL', {
  providedIn: 'root',
  factory: () => environment.apiBaseUrl,
});

/** Online booking of departures from Ohrid: the site's own checkout instead of Obilet */
@Injectable({ providedIn: 'root' })
export class BookingService {
  private readonly http = inject(HttpClient);
  private readonly api = inject(API_BASE_URL);
  private readonly document = inject(DOCUMENT);

  /** Prices, seats and whether sales are open, for one departure on one date (yyyy-MM-dd) */
  options(run: string, to: string, date: string): Observable<BookingOptions> {
    return this.http.get<BookingOptions>(`${this.api}/booking/options`, { params: { run, to, date } });
  }

  /** Holds the seats for 15 minutes and returns the bank's payment form */
  createOrder(request: CreateOrderRequest): Observable<CreatedOrder> {
    return this.http.post<CreatedOrder>(`${this.api}/orders`, request);
  }

  order(orderId: string): Observable<OrderView> {
    return this.http.get<OrderView>(`${this.api}/orders/${encodeURIComponent(orderId)}`);
  }

  /** Sends the ticket email again (at most 3 times an hour) */
  resend(orderId: string): Observable<void> {
    return this.http.post<void>(`${this.api}/orders/${encodeURIComponent(orderId)}/resend`, null);
  }

  /** Cancels the whole booking; the office then refunds it (the price less the fee) */
  cancel(orderId: string): Observable<void> {
    return this.http.post<void>(`${this.api}/orders/${encodeURIComponent(orderId)}/cancel`, { confirmed: true });
  }

  ticket(token: string): Observable<TicketView> {
    return this.http.get<TicketView>(`${this.api}/tickets/${encodeURIComponent(token)}`);
  }

  /** Leaves the site for the bank's payment page by posting its form, as the bank expects */
  goToPayment(gateway: GatewayForm): void {
    const form = this.document.createElement('form');
    form.method = gateway.method || 'POST';
    form.action = gateway.action;
    for (const [name, value] of Object.entries(gateway.fields)) {
      const input = this.document.createElement('input');
      input.type = 'hidden';
      input.name = name;
      input.value = value;
      form.appendChild(input);
    }
    this.document.body.appendChild(form);
    form.submit();
  }
}

/** The API's error code ("SOLD_OUT", …); "NETWORK" when the API couldn't be reached, "SERVER" for other failures */
export function apiErrorOf(error: unknown): ApiErrorBody {
  if (error instanceof HttpErrorResponse) {
    if (error.status === 0) return { error: 'NETWORK' };
    const body = error.error as Partial<ApiErrorBody> | null;
    if (body && typeof body === 'object' && typeof body.error === 'string') {
      return body as ApiErrorBody;
    }
  }
  return { error: 'SERVER' };
}
