package mk.galeb.booking.ticket;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.LockingTransactions;
import mk.galeb.booking.order.OrderRepository;
import mk.galeb.booking.order.OrderStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * What the office does with tickets: send them again (without the customer's hourly limit,
 * optionally to a corrected address), and void one passenger's ticket.
 */
@Service
public class TicketAdmin {

	private static final Logger log = LoggerFactory.getLogger(TicketAdmin.class);

	private final OrderRepository orders;

	private final TicketRepository tickets;

	private final EmailLog emails;

	private final TicketMailer mailer;

	private final LockingTransactions transactions;

	private final Clock clock;

	TicketAdmin(OrderRepository orders, TicketRepository tickets, EmailLog emails, TicketMailer mailer,
			LockingTransactions transactions, Clock clock) {
		this.orders = orders;
		this.tickets = tickets;
		this.emails = emails;
		this.mailer = mailer;
		this.transactions = transactions;
		this.clock = clock;
	}

	/**
	 * Queues the ticket email again and sends it soon.
	 *
	 * @param newEmail a corrected address, or null to keep the order's
	 * @throws BookingException {@code NOT_ISSUED} when the order has no tickets
	 */
	public void resend(long orderId, String newEmail, String staff) {
		long emailId = transactions.run("office resend for order #" + orderId, () -> {
			if (orders.lock(orderId).status() != OrderStatus.ISSUED) {
				throw new BookingException(HttpStatus.CONFLICT, "NOT_ISSUED", "The order has no tickets to send");
			}
			if (newEmail != null) {
				orders.changeEmail(orderId, newEmail);
			}
			return emails.queue(orderId, EmailLog.Kind.RESEND, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
		});
		log.info("Tickets of order #{} resent by {}{}", orderId, staff, newEmail == null ? "" : " to a corrected address");
		mailer.sendSoon(emailId);
	}

	/**
	 * Voids one ticket: the scanner refuses it from now on. Its seat stays counted (seats are
	 * counted per passenger of a paid order); lower or raise the departure's quota if that matters.
	 *
	 * @throws BookingException {@code TICKET_NOT_FOUND} or {@code ALREADY_VOID}
	 */
	public void voidTicket(String ticketNo, String staff) {
		if (!tickets.voidByNumber(ticketNo)) {
			if (tickets.byNumber(ticketNo).isEmpty()) {
				throw new BookingException(HttpStatus.NOT_FOUND, "TICKET_NOT_FOUND", "No such ticket");
			}
			throw new BookingException(HttpStatus.CONFLICT, "ALREADY_VOID", "The ticket is void already");
		}
		log.info("Ticket {} voided by {}", ticketNo, staff);
	}

}
