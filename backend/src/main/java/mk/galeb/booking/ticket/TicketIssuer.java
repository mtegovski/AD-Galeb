package mk.galeb.booking.ticket;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import mk.galeb.booking.booking.BookingRules;
import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.common.LockingTransactions;
import mk.galeb.booking.common.OfficeAlerts;
import mk.galeb.booking.order.OrderPaid;
import mk.galeb.booking.order.OrderRepository;
import mk.galeb.booking.order.OrderStatus;
import mk.galeb.booking.quota.QuotaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/**
 * Issues a paid order's tickets: one per passenger, with its outbound coupon (the booked run and
 * date) and, for a return ticket, an open return coupon. The order becomes ISSUED and its email
 * is queued in the same transaction; the email goes out after the commit.
 * <p>
 * Runs right after the payment is applied (in the bank return's request, or the status check's
 * job), and again from {@link TicketDeliveryJob} for any paid order left without tickets. Only
 * database work happens here: the QR images and the PDF are made when the email is sent.
 * <p>
 * An order paid just before its departure was cancelled gets no tickets: it goes to review, for
 * the ticket office to refund or rebook, and the passenger hears from the cancellation email.
 */
@Component
public class TicketIssuer {

	private static final Logger log = LoggerFactory.getLogger(TicketIssuer.class);

	/** Tries for a free ticket number; a clash is rare (40 random bits) */
	private static final int NUMBER_ATTEMPTS = 5;

	private final OrderRepository orders;

	private final TicketRepository tickets;

	private final EmailLog emails;

	private final TicketTokenSigner signer;

	private final TicketMailer mailer;

	private final BookingRules rules;

	private final LockingTransactions transactions;

	private final QuotaService quota;

	private final OfficeAlerts alerts;

	private final Clock clock;

	TicketIssuer(OrderRepository orders, TicketRepository tickets, EmailLog emails, TicketTokenSigner signer,
			TicketMailer mailer, BookingRules rules, LockingTransactions transactions, QuotaService quota,
			OfficeAlerts alerts, Clock clock) {
		this.orders = orders;
		this.tickets = tickets;
		this.emails = emails;
		this.signer = signer;
		this.mailer = mailer;
		this.rules = rules;
		this.transactions = transactions;
		this.quota = quota;
		this.alerts = alerts;
		this.clock = clock;
	}

	/**
	 * Published after the payment's transaction commits, from the bank return or the status check.
	 * A failure here must not look like a failed payment: it is logged, and the delivery job tries
	 * again.
	 */
	@EventListener
	void onPaid(OrderPaid paid) {
		try {
			issue(paid.orderId());
		}
		catch (RuntimeException e) {
			log.error("Tickets for order {} could not be issued now; the delivery job tries again", paid.publicId(), e);
		}
	}

	/**
	 * Issues the order's tickets if it is PAID; does nothing otherwise (already issued, or not
	 * paid). Safe to call any number of times, from any thread.
	 *
	 * @return whether this call issued them
	 */
	public boolean issue(long orderId) {
		OrderRepository.OrderRow paid = orders.findById(orderId).orElse(null);
		if (paid == null) {
			return false;
		}
		boolean[] cancelled = { false };
		Long emailId = transactions.run("tickets of order " + orderId, () -> {
			// The departure's lock first, then the order's: the order every transaction takes them in
			boolean departureCancelled = quota.lockCancelled(paid.runId(), paid.travelDate());
			if (orders.lock(orderId).status() != OrderStatus.PAID) {
				return null;
			}
			if (departureCancelled) {
				cancelled[0] = orders.changeStatus(orderId, OrderStatus.PAID, OrderStatus.NEEDS_REVIEW,
						CANCELLED_BEFORE_ISSUING, null, null);
				return null;
			}
			OrderRepository.OrderRow order = orders.findById(orderId).orElseThrow();
			LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
			LocalDate returnValidUntil = rules.returnValidUntil(order.travelDate());
			for (TicketRepository.Passenger passenger : tickets.passengersOf(orderId)) {
				long ticketId = insertWithFreeNumber(orderId, passenger, now);
				tickets.insertCoupon(ticketId, "outbound", order.runId(), order.travelDate(), order.travelDate(),
						order.travelDate());
				if (passenger.fare() == FareType.RETURN) {
					tickets.insertCoupon(ticketId, "return", null, null, order.travelDate(), returnValidUntil);
				}
			}
			if (!orders.changeStatus(orderId, OrderStatus.PAID, OrderStatus.ISSUED, null, null, null)) {
				throw new IllegalStateException("Order " + orderId + " left PAID while locked");
			}
			log.info("Order {} issued", order.publicId());
			return emails.queue(orderId, EmailLog.Kind.TICKETS, now);
		});
		if (cancelled[0]) {
			log.warn("Order {} paid for a cancelled departure: no tickets, sent to review", paid.publicId());
			alerts.orderNeedsReview(paid.publicId(),
					"%s on %s %s to %s, %d seat(s)".formatted(paid.runId(), paid.travelDate(), paid.departureTime(),
							paid.toCity(), paid.seats()),
					paid.amountMkd(), paid.email(), paid.phone(), paid.gatewayOrderId(), paid.gatewayRef(),
					CANCELLED_BEFORE_ISSUING);
		}
		if (emailId == null) {
			return false;
		}
		mailer.sendSoon(emailId);
		return true;
	}

	static final String CANCELLED_BEFORE_ISSUING = "Paid, but the departure was cancelled before the tickets were issued";

	private long insertWithFreeNumber(long orderId, TicketRepository.Passenger passenger, LocalDateTime now) {
		for (int attempt = 1;; attempt++) {
			try {
				return tickets.insertTicket(orderId, passenger, TicketNumbers.next(), signer.newToken(), now);
			}
			catch (DuplicateKeyException e) {
				// Only a ticket number clash is worth another try; a second ticket for the passenger isn't
				if (attempt >= NUMBER_ATTEMPTS || !String.valueOf(e.getMessage()).contains("uq_tickets_ticket_no")) {
					throw e;
				}
				log.info("Ticket number clash for order {}, trying another", orderId);
			}
		}
	}

}
