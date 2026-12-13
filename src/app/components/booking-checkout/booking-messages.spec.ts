import {errorMessage, formatDeadline, formatMoney, resultStateOf} from './booking-messages';

describe('booking messages', () => {
  it('never offers "try again" for an order the customer has paid', () => {
    expect(resultStateOf('PAID')).toBe('waiting');
    expect(resultStateOf('NEEDS_REVIEW')).toBe('review');
    expect(resultStateOf('PENDING')).toBe('waiting');
    expect(resultStateOf('FAILED')).toBe('failed');
  });

  it('shows a cancelled departure instead of its tickets, until the office settles the order', () => {
    expect(resultStateOf('ISSUED', true)).toBe('departureCancelled');
    expect(resultStateOf('NEEDS_REVIEW', true)).toBe('departureCancelled');
    expect(resultStateOf('ISSUED', false)).toBe('issued');
    expect(resultStateOf('REFUNDED', true)).toBe('refunded');
    expect(resultStateOf('REBOOKED', true)).toBe('rebooked');
  });

  it('shows a booking the passenger cancelled as waiting for its refund', () => {
    expect(resultStateOf('REFUND_DUE')).toBe('refundDue');
    expect(resultStateOf('REFUND_DUE', true)).toBe('refundDue');
  });

  it('gives the cancellation deadline in Ohrid time, wherever the phone is', () => {
    // 04:30 UTC in December is 05:30 in Skopje
    expect(formatDeadline('en', '2026-12-18T04:30:00Z')).toBe('December 18 at 05:30');
    expect(formatDeadline('mk', '2026-12-18T04:30:00Z')).toContain('05:30');
  });

  it('writes amounts the local way', () => {
    expect(formatMoney('mk', 2300)).toBe('2.300 ден.');
    expect(formatMoney('en', 7050)).toBe('7,050 MKD');
  });

  it('has a message for unknown errors', () => {
    expect(errorMessage({error: 'SOMETHING_NEW'})).toContain('+389 46 260 339');
  });
});
