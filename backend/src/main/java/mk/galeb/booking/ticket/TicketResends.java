package mk.galeb.booking.ticket;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.LockingTransactions;
import mk.galeb.booking.order.OrderRepository;
import mk.galeb.booking.order.OrderStatus;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * The customer asks for the ticket email again. Always to the address given with the order, at
 * most {@value #MAX_PER_HOUR} times an hour, so the endpoint can't be used to flood a mailbox.
 */
@Service
public class TicketResends {

	static final int MAX_PER_HOUR = 3;

	private final OrderRepository orders;

	private final EmailLog emails;

	private final TicketMailer mailer;

	private final LockingTransactions transactions;

	private final Clock clock;

	TicketResends(OrderRepository orders, EmailLog emails, TicketMailer mailer, LockingTransactions transactions,
			Clock clock) {
		this.orders = orders;
		this.emails = emails;
		this.mailer = mailer;
		this.transactions = transactions;
		this.clock = clock;
	}

	/**
	 * @throws BookingException {@code ORDER_NOT_FOUND}, {@code NOT_ISSUED} (no tickets yet), or
	 *                          {@code RESEND_LIMIT}
	 */
	public void resend(String publicId) {
		OrderRepository.OrderRow order = orders.findByPublicId(publicId)
			.orElseThrow(() -> new BookingException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "No such order"));
		long emailId = transactions.run("resend for order " + publicId, () -> {
			// The order's lock makes the count and the insert one step for parallel requests
			if (orders.lock(order.id()).status() != OrderStatus.ISSUED) {
				throw new BookingException(HttpStatus.CONFLICT, "NOT_ISSUED", "The order has no tickets to send");
			}
			LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
			if (emails.resendsSince(order.id(), now.minus(Duration.ofHours(1))) >= MAX_PER_HOUR) {
				throw new BookingException(HttpStatus.TOO_MANY_REQUESTS, "RESEND_LIMIT",
						"The tickets were sent again too often; try again later");
			}
			return emails.queue(order.id(), EmailLog.Kind.RESEND, now);
		});
		mailer.sendSoon(emailId);
	}

}
