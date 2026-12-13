import { ApiErrorBody, ClosedReason, FareType, OrderStatus, PassengerType } from '../../services/booking.models';

/** The office's phone, for messages that send the customer to it */
export const OFFICE_PHONE = { href: 'tel:+38946260339', text: '+389 46 260 339' };

/** Texts the booking pages build in code (the rest are in the templates) */
export const bookingMessages = {
  required: {
    date: $localize`:@@bookErrDateRequired:Изберете датум на патување.`,
    name: $localize`:@@bookErrNameRequired:Внесете име и презиме.`,
    email: $localize`:@@bookErrEmailRequired:Внесете е-пошта.`,
    emailConfirm: $localize`:@@bookErrEmailConfirmRequired:Повторете ја е-поштата.`,
    phone: $localize`:@@bookErrPhoneRequired:Внесете телефонски број.`,
    terms: $localize`:@@bookErrTermsRequired:Прифатете ги условите за да продолжите.`,
  },
  invalid: {
    date: $localize`:@@bookErrDateInvalid:Изберете друг датум.`,
    name: $localize`:@@bookErrNameInvalid:Проверете го името.`,
    email: $localize`:@@bookErrEmailInvalid:Внесете е-пошта во облик ime@primer.mk.`,
    emailConfirm: $localize`:@@bookErrEmailMismatch:Двете е-пошти не се исти.`,
    phone: $localize`:@@bookErrPhoneInvalid:Внесете телефонски број само со бројки, на пр. 070 123 456.`,
    terms: $localize`:@@bookErrTermsRequired:Прифатете ги условите за да продолжите.`,
  },
  tooLong: $localize`:@@bookErrTooLong:Текстот е предолг.`,
  captchaNeeded: $localize`:@@bookErrCaptcha:Почекајте проверката дека не сте робот, па обидете се повторно.`,
  passengerN: (n: number) => $localize`:@@bookPassengerN:Патник ${n}:INDEX:`,
};

export function typeLabel(type: PassengerType): string {
  switch (type) {
    case 'adult': return $localize`:@@bookTypeAdult:Возрасен`;
    case 'student': return $localize`:@@bookTypeStudent:Студент`;
    case 'child': return $localize`:@@bookTypeChild:Дете (4–10 год.)`;
  }
}

export function fareLabel(fare: FareType): string {
  return fare === 'return'
    ? $localize`:@@bookFareReturn:Повратен`
    : $localize`:@@bookFareOneWay:Во еден правец`;
}

/** Why the departure can't be booked for the chosen date */
export function closedReasonMessage(reason: ClosedReason | null): string {
  switch (reason) {
    case 'CUTOFF_PASSED':
      return $localize`:@@bookClosedCutoff:Онлајн продажбата за ова поаѓање заврши: се затвора 60 минути пред поаѓање. Изберете друг датум или купете билет на шалтер.`;
    case 'SOLD_OUT':
      return $localize`:@@bookClosedSoldOut:Нема слободни места за онлајн продажба на овој датум. Изберете друг датум.`;
    case 'OUT_OF_WINDOW':
      return $localize`:@@bookClosedWindow:Онлајн може да резервирате до 60 дена однапред. Изберете поблизок датум.`;
    case 'NO_SERVICE':
      return $localize`:@@bookClosedNoService:Овој автобус не сообраќа на избраниот датум. Изберете друг датум.`;
    default:
      return $localize`:@@bookClosedSales:Онлајн продажбата за ова поаѓање е затворена. Купете билет на шалтер или преку Obilet.`;
  }
}

/** A refused order or a failed request, in the customer's terms */
export function errorMessage(error: ApiErrorBody): string {
  switch (error.error) {
    case 'CUTOFF_PASSED':
    case 'SOLD_OUT':
    case 'OUT_OF_WINDOW':
    case 'NO_SERVICE':
    case 'SALES_CLOSED':
      return closedReasonMessage(error.error);
    case 'NETWORK':
      return $localize`:@@bookErrNetwork:Нема врска со системот за резервации. Проверете ја интернет врската и обидете се повторно.`;
    case 'RATE_LIMITED':
      return $localize`:@@bookErrRateLimited:Премногу обиди за кратко време. Почекајте една минута и обидете се повторно.`;
    case 'CAPTCHA_FAILED':
      return $localize`:@@bookErrCaptchaFailed:Проверката дека не сте робот не успеа. Обидете се повторно.`;
    case 'NOT_BOOKABLE':
      return $localize`:@@bookErrNotBookable:Ова поаѓање не се продава онлајн на нашата страница. Купете билет преку Obilet или на шалтер.`;
    case 'TYPE_NOT_AVAILABLE':
      return $localize`:@@bookErrTypeNotAvailable:Еден од избраните билети не се продава за ова поаѓање. Проверете ги патниците.`;
    case 'TOO_MANY_PASSENGERS':
      return $localize`:@@bookErrTooManyPassengers:Една резервација може да има најмногу 9 патници.`;
    case 'TERMS_NOT_ACCEPTED':
      return bookingMessages.required.terms;
    case 'INVALID_INPUT':
      return $localize`:@@bookErrInvalidInput:Некои податоци не се точни. Проверете ги и обидете се повторно.`;
    default:
      return $localize`:@@bookErrServer:Резервацијата не успеа поради грешка во нашиот систем. Обидете се повторно за неколку минути или јавете се на +389 46 260 339.`;
  }
}

/** The result page's state for an order's status */
export type ResultState =
  | 'waiting' | 'issued' | 'review' | 'failed' | 'expired' | 'cancelled' | 'refunded' | 'rebooked'
  | 'refundDue' | 'departureCancelled' | 'unclear';

/** A paid order on a cancelled departure shows the cancellation, not its tickets or the review */
export function resultStateOf(status: OrderStatus, departureCancelled = false): ResultState {
  if (departureCancelled && (status === 'ISSUED' || status === 'NEEDS_REVIEW')) {
    return 'departureCancelled';
  }
  switch (status) {
    case 'PENDING':
    case 'PAID':
      return 'waiting';
    case 'ISSUED': return 'issued';
    case 'NEEDS_REVIEW': return 'review';
    case 'FAILED': return 'failed';
    case 'EXPIRED': return 'expired';
    case 'CANCELLED': return 'cancelled';
    case 'REFUNDED': return 'refunded';
    case 'REBOOKED': return 'rebooked';
    case 'REFUND_DUE': return 'refundDue';
  }
}

/** "2.300 ден." in Macedonian and Serbian, "2,300 MKD" in English */
export function formatMoney(locale: string, amount: number): string {
  const number = new Intl.NumberFormat(locale === 'en' ? 'en-GB' : 'mk-MK').format(amount);
  return locale === 'en' ? `${number} MKD` : `${number} ден.`;
}

/** A travel date (yyyy-MM-dd) as "сб, 20 декември 2026" in the page's language */
/** A moment such as a cancellation deadline, as it is in Ohrid: "18 декември, 05:30" */
export function formatDeadline(locale: string, instant: string): string {
  return new Intl.DateTimeFormat(locale, {
    day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit', hourCycle: 'h23', timeZone: 'Europe/Skopje',
  }).format(new Date(instant));
}

export function formatTravelDate(locale: string, date: string): string {
  return new Intl.DateTimeFormat(locale, { weekday: 'short', day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC' })
    .format(new Date(`${date}T00:00:00Z`));
}
