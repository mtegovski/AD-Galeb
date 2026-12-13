package mk.galeb.booking.order;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

import mk.galeb.booking.common.LockingTransactions;
import mk.galeb.booking.common.OfficeAlerts;
import mk.galeb.booking.common.SiteLocale;
import mk.galeb.booking.payment.GatewayResult;
import mk.galeb.booking.payment.InvalidGatewaySignatureException;
import mk.galeb.booking.payment.PaymentGateway;
import mk.galeb.booking.quota.QuotaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Applies what the bank says about a payment, whether it comes back through the customer's
 * browser or from a status check (docs/online-booking.md §7–8).
 * <ul>
 * <li>An approval of the order's exact amount makes it PAID. If its seat hold had run out, it is
 * PAID only if its seats are still free; otherwise NEEDS_REVIEW, and the office is alerted.</li>
 * <li>A different amount or currency, or an approval after a decline, is NEEDS_REVIEW.</li>
 * <li>An approval for an order sent to review unpaid (the bank said "pending" for too long) is
 * handled like a late payment, and the office is told the outcome.</li>
 * <li>A decline makes an unpaid order FAILED.</li>
 * <li>Repeats change nothing: every change is conditional on the status it starts from.</li>
 * </ul>
 */
@Service
public class PaymentResults {

	private static final Logger log = LoggerFactory.getLogger(PaymentResults.class);

	/** Field names of a forged return kept for the record, at most */
	private static final int MAX_FORGED_FIELDS = 50;

	private final PaymentGateway gateway;

	private final OrderRepository orders;

	private final QuotaService quota;

	private final LockingTransactions transactions;

	private final OfficeAlerts alerts;

	private final ApplicationEventPublisher events;

	private final DepartureCancellations cancellations;

	private final Clock clock;

	PaymentResults(PaymentGateway gateway, OrderRepository orders, QuotaService quota,
			LockingTransactions transactions, OfficeAlerts alerts, ApplicationEventPublisher events,
			DepartureCancellations cancellations, Clock clock) {
		this.gateway = gateway;
		this.orders = orders;
		this.quota = quota;
		this.transactions = transactions;
		this.alerts = alerts;
		this.events = events;
		this.cancellations = cancellations;
		this.clock = clock;
	}

	/** Which order a payment return was about, to send the customer to its result page */
	public record ReturnedOrder(String publicId, SiteLocale locale) {
	}

	/**
	 * The bank's result, posted back through the customer's browser. A result that can't be applied
	 * is logged and left to the status check; database errors reach the caller, which must still
	 * redirect the customer.
	 *
	 * @return the order, if the result could be tied to one
	 */
	public Optional<ReturnedOrder> handleReturn(Map<String, String> params) {
		GatewayResult result;
		try {
			result = gateway.verifyReturn(params);
		}
		catch (InvalidGatewaySignatureException | IllegalArgumentException | NullPointerException e) {
			log.warn("Payment return refused: {}", e.getMessage());
			// Anyone can post here: keep what helps investigate, not what they sent
			orders.insertPaymentEvent(null, "return", false,
					Map.of("fieldNames", params.keySet().stream().sorted().limit(MAX_FORGED_FIELDS).toList(),
							"fieldCount", params.size()),
					nowUtc());
			return Optional.empty();
		}

		Optional<OrderRepository.OrderRow> found = orders.findByGatewayOrderId(result.gatewayOrderId());
		if (found.isEmpty()) {
			log.warn("Payment return for an unknown order {}", result.gatewayOrderId());
			orders.insertPaymentEvent(null, "return", true, params, nowUtc());
			return Optional.empty();
		}
		OrderRepository.OrderRow order = found.get();
		orders.insertPaymentEvent(order.id(), "return", true, params, nowUtc());
		try {
			if (result.approved()) {
				applyApproved(order, result.amountMinor(), result.currency(), result.reference(), "return");
			}
			else {
				applyDeclined(order, "return: " + result.errorMessage());
			}
		}
		catch (RuntimeException e) {
			// The order stays as it was; the status check applies the bank's answer later
			log.error("Payment return for order {} could not be applied", order.publicId(), e);
		}
		return Optional.of(new ReturnedOrder(order.publicId(), order.locale()));
	}

	/**
	 * The bank approved the order's payment.
	 *
	 * @param amountMinor what the bank charged, in deni; null if it didn't say (then the order is
	 *                    sent for review, since the amount can't be checked)
	 * @return the order's status afterwards
	 */
	public OrderStatus applyApproved(OrderRepository.OrderRow order, Long amountMinor, String currency,
			String reference, String source) {
		boolean amountMatches = amountMinor != null && amountMinor == order.amountMkd() * 100L
				&& GatewayResult.MKD.equals(currency);

		Change change = transactions.run("payment of order " + order.publicId(), () -> {
			// Seat lock first, then the order row: the same order as creating an order
			QuotaService.Room room = quota.roomForPaidOrder(order.runId(), order.travelDate(), order.id(),
					order.seats());
			OrderRepository.LockedOrder locked = orders.lock(order.id());
			// Read after the lock: whoever held it before may have counted this hold as expired
			LocalDateTime now = nowUtc();
			OrderStatus current = locked.status();
			boolean unpaid = current == OrderStatus.PENDING || current == OrderStatus.EXPIRED
					|| (current == OrderStatus.NEEDS_REVIEW && !locked.paid());

			String reason;
			if (unpaid) {
				boolean stillHeld = current == OrderStatus.PENDING && order.heldUntil().isAfter(now);
				if (room == QuotaService.Room.CANCELLED) {
					// Even within the hold: the bus doesn't run, so no tickets; the office refunds or rebooks
					reason = "Paid for a departure the office cancelled";
				}
				else if (!amountMatches) {
					reason = "The bank charged %s (currency %s); the order is %d MKD (807)".formatted(
							amountMinor == null ? "an unknown amount" : formatMinor(amountMinor), currency,
							order.amountMkd());
				}
				else if (stillHeld) {
					reason = null;
				}
				else {
					reason = switch (room) {
						case FITS -> null;
						case FULL -> "Paid after the seat hold ran out, and the departure has no free online seats left";
						case SALES_CLOSED -> "Paid after the seat hold ran out, and online sales for the departure are closed";
						case CANCELLED -> throw new IllegalStateException("handled above");
					};
				}
			}
			else if (current == OrderStatus.FAILED) {
				reason = "The bank approved a payment for an order it had declined";
			}
			else {
				return Change.none(current); // already paid, issued, in review with a payment, or closed
			}

			OrderStatus target = reason == null ? OrderStatus.PAID : OrderStatus.NEEDS_REVIEW;
			boolean changed = orders.changeStatus(order.id(), current, target, reason, reference, now);
			if (!changed) {
				return Change.none(current);
			}
			Long cancellationEmail = room == QuotaService.Room.CANCELLED
					? cancellations.tellLatePayer(order.id(), order.runId(), order.travelDate()) : null;
			return new Change(current, target, reason, true, cancellationEmail);
		});

		afterCommit(order, change, reference, source);
		return change.to();
	}

	/** The bank declined the payment: an order without a payment fails */
	public OrderStatus applyDeclined(OrderRepository.OrderRow order, String source) {
		return transactions.run("decline of order " + order.publicId(), () -> {
			OrderRepository.LockedOrder locked = orders.lock(order.id());
			OrderStatus current = locked.status();
			boolean unpaid = current == OrderStatus.PENDING || current == OrderStatus.EXPIRED
					|| (current == OrderStatus.NEEDS_REVIEW && !locked.paid());
			if (unpaid && orders.changeStatus(order.id(), current, OrderStatus.FAILED, null, null, null)) {
				log.info("Order {} payment declined ({}), was {}", order.publicId(), source, current);
				return OrderStatus.FAILED;
			}
			return current;
		});
	}

	/** The bank never saw a payment for the order, long after its hold ran out */
	public boolean expire(OrderRepository.OrderRow order) {
		boolean expired = orders.changeStatus(order.id(), OrderStatus.PENDING, OrderStatus.EXPIRED, null, null, null);
		if (expired) {
			log.info("Order {} expired: the bank never saw a payment", order.publicId());
		}
		return expired;
	}

	/**
	 * Something only the office can settle, for an order still PENDING and not paid. Its seats stop
	 * counting until a payment arrives.
	 */
	public boolean sendToReview(OrderRepository.OrderRow order, String reason) {
		boolean changed = orders.changeStatus(order.id(), OrderStatus.PENDING, OrderStatus.NEEDS_REVIEW, reason,
				null, null);
		if (changed) {
			log.warn("Order {} needs review: {}", order.publicId(), reason);
			alertReview(order, null, reason);
		}
		return changed;
	}

	private void afterCommit(OrderRepository.OrderRow order, Change change, String reference, String source) {
		if (!change.changed()) {
			log.info("Payment approval for order {} ({}) changed nothing: it is {}", order.publicId(), source,
					change.to());
			return;
		}
		if (change.to() == OrderStatus.PAID) {
			log.info("Order {} paid ({}), was {}", order.publicId(), source, change.from());
			events.publishEvent(new OrderPaid(order.id(), order.publicId()));
			if (change.from() == OrderStatus.NEEDS_REVIEW) {
				alerts.reviewResolved(order.publicId(),
						"The bank approved the payment late and the seats were still free: the order is now PAID. "
								+ "Nothing to refund.");
			}
		}
		else {
			log.warn("Order {} needs review ({}): {}", order.publicId(), source, change.reason());
			alertReview(order, reference, change.reason());
			if (change.cancellationEmail() != null) {
				log.info("Order {} paid after its passengers were told of the cancellation: telling it too",
						order.publicId());
				cancellations.send(change.cancellationEmail());
			}
		}
	}

	private void alertReview(OrderRepository.OrderRow order, String reference, String reason) {
		alerts.orderNeedsReview(order.publicId(),
				"%s on %s %s to %s, %d seat(s)".formatted(order.runId(), order.travelDate(), order.departureTime(),
						order.toCity(), order.seats()),
				order.amountMkd(), order.email(), order.phone(), order.gatewayOrderId(),
				reference != null ? reference : order.gatewayRef(), reason);
	}

	private static String formatMinor(long amountMinor) {
		return "%d.%02d".formatted(amountMinor / 100, amountMinor % 100);
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
	}

	/** What a payment did to the order */
	/** @param cancellationEmail queued for a late payer of a cancelled departure; null otherwise */
	private record Change(OrderStatus from, OrderStatus to, String reason, boolean changed, Long cancellationEmail) {

		static Change none(OrderStatus status) {
			return new Change(status, status, null, false, null);
		}

	}

}
