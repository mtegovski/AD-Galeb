import {
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  LOCALE_ID,
  PLATFORM_ID,
  signal,
  viewChild,
} from '@angular/core';
import { isPlatformBrowser, Location } from '@angular/common';
import {
  AbstractControl,
  FormArray,
  FormControl,
  FormGroup,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { Subscription } from 'rxjs';
import { apiErrorOf, BookingService } from '../../services/booking.service';
import { ApiErrorBody, BookingOptions, FareType, PassengerType } from '../../services/booking.models';
import { TurnstileService } from '../../services/turnstile.service';
import { AnalyticsService } from '../../services/analytics.service';
import { TicketService } from '../../services/ticket.service';
import { Locale } from '../../utils/languages.util';
import { translateCity } from '../../utils/trip-selector.util';
import { BOOKING_RULES, bookableDates, isIsoDate } from '../../utils/booking-eligibility.util';
import { OHRID_BOARDING_POINT } from '../../data/trip-selector.data';
import {
  bookingMessages,
  closedReasonMessage,
  errorMessage,
  fareLabel,
  formatMoney,
  formatTravelDate,
  typeLabel,
} from './booking-messages';

type PassengerForm = FormGroup<{
  name: FormControl<string>;
  type: FormControl<PassengerType>;
  fare: FormControl<FareType>;
}>;

/** Same check as the API (CreateOrderRequest.phone) */
const PHONE_PATTERN = /^\+?[0-9][0-9 ()/-]{5,30}$/;

/** "confirm email" must repeat "email" */
function emailsMatch(group: AbstractControl): ValidationErrors | null {
  const email = group.get('email')?.value?.trim().toLowerCase();
  const confirm = group.get('emailConfirm');
  if (!confirm) return null;
  const mismatch = !!confirm.value && email !== confirm.value.trim().toLowerCase();
  const { mismatch: _, ...others } = confirm.errors ?? {};
  confirm.setErrors(mismatch ? { ...others, mismatch: true } : Object.keys(others).length ? others : null);
  return null;
}

/** A field the error summary links to */
interface FieldError {
  id: string;
  message: string;
}

/**
 * /book?run=R3-1745&to=BEG(&date=2026-12-20): the checkout for one departure from Ohrid. Prerendered
 * as an empty shell; everything is loaded in the browser. Sends the customer to the bank's page.
 */
@Component({
  selector: 'booking-checkout',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './booking-checkout.component.html',
  host: { ngSkipHydration: 'true' },
})
export class BookingCheckoutComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly location = inject(Location);
  private readonly booking = inject(BookingService);
  private readonly turnstile = inject(TurnstileService);
  private readonly analytics = inject(AnalyticsService);
  private readonly tickets = inject(TicketService);
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly destroyRef = inject(DestroyRef);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));

  readonly locale = inject(LOCALE_ID) as Locale;
  readonly text = bookingMessages;
  readonly boarding = OHRID_BOARDING_POINT;

  private readonly params = this.route.snapshot.queryParamMap;
  readonly run = this.params.get('run') ?? '';
  readonly askedTo = this.params.get('to') ?? '';

  /** The departure's options for the chosen date; null until loaded */
  readonly options = signal<BookingOptions | null>(null);
  readonly loading = signal(true);
  /** Why the departure couldn't be loaded (an API error code) */
  readonly loadError = signal<string | null>(null);
  /** Set after a refused order: shown as a status message above the Pay button */
  readonly orderError = signal<ApiErrorBody | null>(null);
  readonly sending = signal(false);
  readonly submitted = signal(false);
  readonly fieldErrors = signal<FieldError[]>([]);
  readonly captchaToken = signal<string | null>(null);
  readonly captchaEnabled = this.turnstile.enabled;

  readonly errorSummary = viewChild<ElementRef<HTMLElement>>('errorSummary');
  readonly statusMessage = viewChild<ElementRef<HTMLElement>>('statusMessage');
  readonly captchaHost = viewChild<ElementRef<HTMLElement>>('captcha');
  private captchaWidget?: string;
  private captchaStarted = false;

  readonly form = this.fb.group(
    {
      date: this.fb.control('', Validators.required),
      passengers: this.fb.array<PassengerForm>([]),
      email: this.fb.control('', [Validators.required, Validators.email, Validators.maxLength(254)]),
      emailConfirm: this.fb.control('', Validators.required),
      phone: this.fb.control('', [Validators.required, Validators.pattern(PHONE_PATTERN)]),
      acceptTerms: this.fb.control(false, Validators.requiredTrue),
    },
    { validators: emailsMatch },
  );

  get passengers(): FormArray<PassengerForm> {
    return this.form.controls.passengers;
  }

  /** The form's value as a signal, so totals follow every change */
  private readonly value = toSignal(this.form.valueChanges, { initialValue: this.form.getRawValue() });

  readonly dates = computed(() => bookableDates(this.options()?.departureTime ?? '23:59'));
  readonly toName = computed(() => translateCity(this.options()?.to ?? this.askedTo, this.locale));
  readonly fromName = translateCity('OHR', this.locale);

  readonly typesOffered = computed<PassengerType[]>(() => {
    const fares = this.options()?.fares;
    if (!fares) return ['adult'];
    return [
      'adult',
      ...(fares.student?.return !== undefined ? (['student'] as const) : []),
      ...(fares.child && (fares.child.one_way !== undefined || fares.child.return !== undefined) ? (['child'] as const) : []),
    ];
  });

  /** Most passengers one order can have: 9, or fewer when fewer seats are left */
  readonly maxPassengers = computed(() =>
    Math.max(1, Math.min(BOOKING_RULES.maxPassengers, this.options()?.seatsLeft ?? BOOKING_RULES.maxPassengers)));

  readonly lines = computed(() => {
    this.value();
    return this.passengers.controls.map(p => ({
      type: p.controls.type.value,
      fare: p.controls.fare.value,
      price: this.price(p.controls.type.value, p.controls.fare.value) ?? 0,
    }));
  });

  readonly total = computed(() => this.lines().reduce((sum, line) => sum + line.price, 0));

  readonly salesOpen = computed(() => this.options()?.salesOpen === true);

  /** Obilet's page for this trip, offered when the site can't sell it */
  readonly obiletUrl = computed(() => {
    const options = this.options();
    return this.tickets.departureUrl(this.locale, 'OHR', options?.to ?? this.askedTo, options?.departureTime ?? '00:00');
  });

  private optionsRequest?: Subscription;

  constructor() {
    this.addPassenger();
    const requested = this.params.get('date');
    if (!this.run || !this.askedTo) {
      this.loading.set(false);
      this.loadError.set('NOT_BOOKABLE');
      return;
    }
    if (!this.isBrowser) return;

    this.form.controls.date.setValue(isIsoDate(requested) ? requested : bookableDates('23:59').min, { emitEvent: false });
    this.loadOptions(true);
    this.form.controls.date.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(date => {
      if (isIsoDate(date)) {
        this.updateUrl(date);
        this.loadOptions(false);
      }
    });

    // Back from the bank's page: the browser may show this page as it was left, still "sending"
    const onPageShow = (event: PageTransitionEvent) => {
      if (event.persisted) {
        this.sending.set(false);
        this.resetCaptcha();
        this.loadOptions(false);
      }
    };
    window.addEventListener('pageshow', onPageShow);
    this.destroyRef.onDestroy(() => {
      window.removeEventListener('pageshow', onPageShow);
      this.optionsRequest?.unsubscribe();
      if (this.captchaWidget) this.turnstile.remove(this.captchaWidget);
    });

    // The widget's place appears once the departure has loaded
    effect(() => {
      const host = this.captchaHost()?.nativeElement;
      if (host && !this.captchaStarted) {
        this.captchaStarted = true;
        void this.renderCaptcha(host);
      }
    });
  }

  /** Loads seats and prices for the chosen date; the first load also picks the earliest open date */
  private loadOptions(first: boolean): void {
    const date = this.form.controls.date.value;
    this.loading.set(true);
    this.optionsRequest?.unsubscribe();
    this.optionsRequest = this.booking.options(this.run, this.askedTo, date).subscribe({
      next: options => {
        // Today's sales may already be closed: start on the first date that can be booked
        if (first && options.closedReason === 'CUTOFF_PASSED' && !this.params.get('date')) {
          const next = bookableDates(options.departureTime).min;
          if (next !== date) {
            this.form.controls.date.setValue(next);
            return;
          }
        }
        this.options.set(options);
        this.loadError.set(null);
        this.loading.set(false);
        this.fitPassengersTo(options);
      },
      error: error => {
        this.loading.set(false);
        if (first || !this.options()) {
          this.loadError.set(apiErrorOf(error).error);
        } else {
          // Keep the form, so another date can be tried
          this.orderError.set(apiErrorOf(error));
        }
      },
    });
  }

  private updateUrl(date: string): void {
    const url = this.router.createUrlTree([], {
      relativeTo: this.route,
      queryParams: { run: this.run, to: this.askedTo, date },
    });
    this.location.replaceState(this.router.serializeUrl(url));
  }

  /** After a new date or fares: drop types and fares the departure doesn't sell */
  private fitPassengersTo(options: BookingOptions): void {
    for (const passenger of this.passengers.controls) {
      if (!this.typesOffered().includes(passenger.controls.type.value)) {
        passenger.controls.type.setValue('adult');
      }
      this.fitFare(passenger);
    }
    while (this.passengers.length > Math.max(1, Math.min(BOOKING_RULES.maxPassengers, options.seatsLeft))) {
      this.passengers.removeAt(this.passengers.length - 1);
    }
  }

  price(type: PassengerType, fare: FareType): number | undefined {
    return this.options()?.fares[type]?.[fare];
  }

  /** The fares a passenger of this type can choose; students only travel on return tickets */
  faresFor(type: PassengerType): FareType[] {
    if (type === 'student') return ['return'];
    return (['one_way', 'return'] as const).filter(fare => this.price(type, fare) !== undefined);
  }

  private fitFare(passenger: PassengerForm): void {
    const offered = this.faresFor(passenger.controls.type.value);
    if (offered.length && !offered.includes(passenger.controls.fare.value)) {
      passenger.controls.fare.setValue(offered[0]);
    }
  }

  onTypeChange(passenger: PassengerForm): void {
    this.fitFare(passenger);
  }

  addPassenger(): void {
    if (this.passengers.length >= this.maxPassengers()) return;
    const passenger: PassengerForm = this.fb.group({
      name: this.fb.control('', [Validators.required, Validators.maxLength(120)]),
      type: this.fb.control<PassengerType>('adult'),
      fare: this.fb.control<FareType>('one_way'),
    });
    this.fitFare(passenger);
    this.passengers.push(passenger);
  }

  removePassenger(index: number): void {
    if (this.passengers.length > 1) {
      this.passengers.removeAt(index);
    }
  }

  /** Errors show once a filled-in field is left, or for every field after Pay */
  showError(control: AbstractControl): boolean {
    this.value();
    return control.invalid && (this.submitted() || (control.touched && control.value !== '' && control.value !== false));
  }

  fieldError(control: AbstractControl, field: 'name' | 'email' | 'emailConfirm' | 'phone' | 'terms' | 'date'): string {
    const errors = control.errors ?? {};
    if (errors['required']) return this.text.required[field];
    if (errors['maxlength']) return this.text.tooLong;
    // A format error, or one the API found (its own texts are English: use ours)
    return this.text.invalid[field];
  }

  pay(): void {
    this.submitted.set(true);
    this.orderError.set(null);
    this.form.markAllAsTouched();
    const options = this.options();
    if (!options || !options.salesOpen || this.sending()) return;

    const errors = this.collectErrors();
    if (this.captchaEnabled && !this.captchaToken()) {
      errors.push({ id: 'captcha', message: this.text.captchaNeeded });
    }
    this.fieldErrors.set(errors);
    if (errors.length) {
      queueMicrotask(() => this.errorSummary()?.nativeElement.focus());
      return;
    }

    const value = this.form.getRawValue();
    const passengers = value.passengers.map(p => ({ name: p.name.trim(), type: p.type, fare: p.fare }));
    this.sending.set(true);
    this.booking
      .createOrder({
        run: options.run,
        to: options.to,
        date: options.date,
        locale: this.locale,
        email: value.email.trim(),
        phone: value.phone.trim(),
        passengers,
        acceptTerms: value.acceptTerms,
        ...(this.captchaToken() && { captchaToken: this.captchaToken()! }),
      })
      .subscribe({
        next: order => {
          this.analytics.beginCheckout(order.orderId, order.amountMkd, options,
            this.lines().map(line => ({ type: line.type, fare: line.fare, price: line.price })));
          // Stays "sending" while the browser leaves for the bank
          this.booking.goToPayment(order.gateway);
        },
        error: error => this.refused(apiErrorOf(error)),
      });
  }

  /** The API refused the order: say why, next to the field or above the Pay button */
  private refused(error: ApiErrorBody): void {
    this.sending.set(false);
    // A Turnstile token works once
    this.resetCaptcha();

    const fields = error.details?.fields;
    if (error.error === 'INVALID_INPUT' && fields) {
      for (const path of Object.keys(fields)) {
        this.controlAt(path)?.setErrors({ server: true });
      }
      const summary = this.collectErrors();
      if (summary.length) {
        this.fieldErrors.set(summary);
        queueMicrotask(() => this.errorSummary()?.nativeElement.focus());
        return;
      }
    }
    this.orderError.set(error);
    queueMicrotask(() => this.statusMessage()?.nativeElement.focus());
    if (['SOLD_OUT', 'SALES_CLOSED', 'CUTOFF_PASSED', 'OUT_OF_WINDOW', 'NO_SERVICE'].includes(error.error)) {
      this.loadOptions(false);
    }
  }

  /** "passengers[1].name" → that passenger's name control */
  private controlAt(path: string): AbstractControl | null {
    const passenger = path.match(/^passengers\[(\d+)]\.(name|type|fare)$/);
    if (passenger) return this.passengers.at(Number(passenger[1]))?.get(passenger[2]) ?? null;
    return this.form.get(path);
  }

  /** Every invalid field, in page order, for the error summary */
  private collectErrors(): FieldError[] {
    const errors: FieldError[] = [];
    const c = this.form.controls;
    if (c.date.invalid) errors.push({ id: 'date', message: this.fieldError(c.date, 'date') });
    this.passengers.controls.forEach((p, i) => {
      if (p.controls.name.invalid) {
        errors.push({ id: `p${i}-name`, message: `${this.text.passengerN(i + 1)}: ${this.fieldError(p.controls.name, 'name')}` });
      }
    });
    if (c.email.invalid) errors.push({ id: 'email', message: this.fieldError(c.email, 'email') });
    if (c.emailConfirm.invalid) errors.push({ id: 'email-confirm', message: this.fieldError(c.emailConfirm, 'emailConfirm') });
    if (c.phone.invalid) errors.push({ id: 'phone', message: this.fieldError(c.phone, 'phone') });
    if (c.acceptTerms.invalid) errors.push({ id: 'terms', message: this.fieldError(c.acceptTerms, 'terms') });
    return errors;
  }

  focusField(event: Event, id: string): void {
    event.preventDefault();
    document.getElementById(id)?.focus();
  }

  private async renderCaptcha(host: HTMLElement): Promise<void> {
    try {
      this.captchaWidget = await this.turnstile.render(host, this.locale, token => this.captchaToken.set(token));
    } catch {
      this.captchaToken.set(null);
    }
  }

  private resetCaptcha(): void {
    this.captchaToken.set(null);
    if (this.captchaWidget) this.turnstile.reset(this.captchaWidget);
  }

  // Labels for the template
  readonly typeLabel = (type: PassengerType) => typeLabel(type);
  readonly fareLabel = (fare: FareType) => fareLabel(fare);
  readonly errorMessage = (error: ApiErrorBody) => errorMessage(error);
  readonly closedReasonMessage = closedReasonMessage;

  formatDate(date: string): string {
    return formatTravelDate(this.locale, date);
  }

  money(amount: number): string {
    return formatMoney(this.locale, amount);
  }

  boardingLabel(): string | null {
    return this.boarding?.label?.[this.locale] ?? null;
  }

  mapUrl(): string | null {
    return this.boarding ? `https://www.google.com/maps/search/?api=1&query=${this.boarding.lat},${this.boarding.lng}` : null;
  }
}
