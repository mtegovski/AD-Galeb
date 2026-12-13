/** The booking API's JSON (docs/online-booking.md §10) */

export type PassengerType = 'adult' | 'student' | 'child';
export type FareType = 'one_way' | 'return';

/** One-way and return price in MKD; a missing one isn't sold */
export interface Prices {
  one_way?: number;
  return?: number;
}

export interface FareTable {
  adult: Prices;
  /** Students travel on return tickets only */
  student: Prices | null;
  /** Children 4–10, international fares only */
  child: Prices | null;
}

export type ClosedReason = 'CUTOFF_PASSED' | 'SOLD_OUT' | 'SALES_CLOSED' | 'OUT_OF_WINDOW' | 'NO_SERVICE';

/** GET /booking/options: one departure on one date */
export interface BookingOptions {
  run: string;
  routeId: string;
  from: string;
  /** May differ from the asked one: Skopje via Bitola is "SKPBIT" */
  to: string;
  date: string;
  departureTime: string;
  arrivalTime: string;
  arrivalDayOffset: number;
  international: boolean;
  fares: FareTable;
  returnValidUntil: string;
  seatsLeft: number;
  salesOpen: boolean;
  closedReason: ClosedReason | null;
}

export interface OrderPassenger {
  name: string;
  type: PassengerType;
  fare: FareType;
}

export interface CreateOrderRequest {
  run: string;
  to: string;
  date: string;
  locale: string;
  email: string;
  phone: string;
  passengers: OrderPassenger[];
  acceptTerms: boolean;
  captchaToken?: string;
}

/** The bank's payment page, opened by posting these fields */
export interface GatewayForm {
  action: string;
  method: string;
  fields: Record<string, string>;
}

export interface CreatedOrder {
  orderId: string;
  amountMkd: number;
  heldUntil: string;
  gateway: GatewayForm;
}

export type OrderStatus =
  | 'PENDING' | 'PAID' | 'ISSUED' | 'FAILED' | 'EXPIRED' | 'CANCELLED' | 'REFUNDED' | 'NEEDS_REVIEW' | 'REBOOKED'
  | 'REFUND_DUE';

/** Cancelling the booking online: open until the deadline; the office refunds the price less the fee */
export interface CancellationOffer {
  open: boolean;
  /** ISO instant */
  until: string;
  refundMkd: number;
  feeMkd: number;
}

export interface OrderTicket {
  ticketNo: string;
  name: string;
  type: PassengerType;
  fare: FareType;
  returnValidUntil?: string;
  qrUrl: string;
  viewUrl: string;
}

/** GET /orders/{publicId} */
export interface OrderView {
  status: OrderStatus;
  run: string;
  to: string;
  date: string;
  departureTime: string;
  arrivalTime?: string;
  arrivalDayOffset?: number;
  amountMkd: number;
  emailMasked: string;
  heldUntil?: string;
  /** The office cancelled the departure: the passenger settles a refund or another departure at the ticket office */
  departureCancelled: boolean;
  /** Absent when the booking can't be cancelled online */
  cancellation?: CancellationOffer;
  /** REFUND_DUE: what the office refunds */
  refundMkd?: number;
  passengers: { name: string; type: PassengerType; fare: FareType; priceMkd: number }[];
  emailStatus?: 'QUEUED' | 'SENT' | 'FAILED';
  tickets?: OrderTicket[];
  pdfUrl?: string;
}

/** GET /tickets/{token} */
export interface TicketView {
  ticketNo: string;
  name: string;
  type: PassengerType;
  fare: FareType;
  priceMkd: number;
  status: 'VALID' | 'VOID';
  returnValidUntil?: string;
  run: string;
  from: string;
  to: string;
  fromName: string;
  toName: string;
  date: string;
  departureTime: string;
  arrivalTime?: string;
  arrivalDayOffset?: number;
  boarding?: { lat: number; lng: number; label?: string; mapUrl: string };
  locale: string;
  qrUrl: string;
}

/** The API's error body */
export interface ApiErrorBody {
  error: string;
  message?: string;
  details?: { fields?: Record<string, string>; seatsLeft?: number; [key: string]: unknown };
}
