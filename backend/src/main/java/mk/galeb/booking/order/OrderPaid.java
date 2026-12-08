package mk.galeb.booking.order;

/**
 * Published after an order's payment is confirmed and committed (status PAID). Ticket issuing
 * (phase 4) listens for it; the scheduled job also picks up PAID orders without tickets, so a
 * missed event delays tickets but never loses them.
 */
public record OrderPaid(long orderId, String publicId) {
}
