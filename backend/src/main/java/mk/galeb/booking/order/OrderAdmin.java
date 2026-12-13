package mk.galeb.booking.order;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.LockingTransactions;
import mk.galeb.booking.ticket.TicketRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * The office's decisions on an order: mark it refunded (after refunding in the bank's portal),
 * issue the tickets of a paid order that was held for review, or close one that was never paid.
 * Each is a conditional change under the order's row lock (no departure lock is taken, so these
 * can't deadlock with the payment transactions), recorded with the staff member's name.
 */
@Service
public class OrderAdmin {

	private static final Logger log = LoggerFactory.getLogger(OrderAdmin.class);

	private final OrderRepository orders;

	private final TicketRepository tickets;

	private final LockingTransactions transactions;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	OrderAdmin(OrderRepository orders, TicketRepository tickets, LockingTransactions transactions,
			ApplicationEventPublisher events, Clock clock) {
		this.orders = orders;
		this.tickets = tickets;
		this.transactions = transactions;
		this.events = events;
		this.clock = clock;
	}

	/**
	 * REFUNDED, with every ticket void and its seats free again. For a paid order (issued, paid or
	 * in review with a payment); the money itself is returned in the bank's portal.
	 *
	 * @throws BookingException {@code ORDER_NOT_FOUND} or {@code WRONG_STATUS}
	 */
	public void refund(String publicId, String staff) {
		OrderRepository.OrderRow order = find(publicId);
		int voided = transactions.run("refund of order " + publicId, () -> {
			OrderRepository.LockedOrder locked = orders.lock(order.id());
			boolean paid = locked.status() == OrderStatus.ISSUED || locked.status() == OrderStatus.PAID
					|| (locked.status() == OrderStatus.NEEDS_REVIEW && locked.paid());
			if (!paid || !orders.changeStatus(order.id(), locked.status(), OrderStatus.REFUNDED, order.reviewReason(),
					null, null)) {
				throw wrongStatus();
			}
			orders.insertPaymentEvent(order.id(), "refund", null, Map.of("markedRefundedBy", staff), now());
			return tickets.voidAllOf(order.id());
		});
		log.info("Order {} marked refunded by {} ({} tickets voided)", publicId, staff, voided);
	}

	/**
	 * A paid order held for review gets its tickets after all (the office found room, or accepts
	 * the amount): PAID, and the tickets are issued and emailed as after any payment.
	 *
	 * @throws BookingException {@code ORDER_NOT_FOUND} or {@code WRONG_STATUS}
	 */
	public void issueReviewed(String publicId, String staff) {
		OrderRepository.OrderRow order = find(publicId);
		transactions.run("issue reviewed order " + publicId, () -> {
			OrderRepository.LockedOrder locked = orders.lock(order.id());
			if (locked.status() != OrderStatus.NEEDS_REVIEW || !locked.paid()
					|| !orders.changeStatus(order.id(), OrderStatus.NEEDS_REVIEW, OrderStatus.PAID,
							reason("Issued by " + staff + " after review: " + order.reviewReason()), null, null)) {
				throw wrongStatus();
			}
			return null;
		});
		log.info("Order {} released for issuing by {}", publicId, staff);
		events.publishEvent(new OrderPaid(order.id(), order.publicId()));
	}

	/**
	 * Closes an order held for review that the bank never charged (checked in its portal).
	 *
	 * @throws BookingException {@code ORDER_NOT_FOUND} or {@code WRONG_STATUS}
	 */
	public void cancelUnpaid(String publicId, String staff) {
		OrderRepository.OrderRow order = find(publicId);
		transactions.run("cancel order " + publicId, () -> {
			OrderRepository.LockedOrder locked = orders.lock(order.id());
			if (locked.status() != OrderStatus.NEEDS_REVIEW || locked.paid()
					|| !orders.changeStatus(order.id(), OrderStatus.NEEDS_REVIEW, OrderStatus.CANCELLED,
							order.reviewReason(), null, null)) {
				throw wrongStatus();
			}
			return null;
		});
		log.info("Unpaid order {} cancelled by {}", publicId, staff);
	}

	private OrderRepository.OrderRow find(String publicId) {
		return orders.findByPublicId(publicId)
			.orElseThrow(() -> new BookingException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "No such order"));
	}

	/** review_reason holds 255 characters */
	private static String reason(String text) {
		return text.length() <= 255 ? text : text.substring(0, 255);
	}

	private LocalDateTime now() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
	}

	private static BookingException wrongStatus() {
		return new BookingException(HttpStatus.CONFLICT, "WRONG_STATUS", "The order isn't in a state for this");
	}

}
