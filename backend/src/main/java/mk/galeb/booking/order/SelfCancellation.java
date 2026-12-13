package mk.galeb.booking.order;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Map;

import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.LockingTransactions;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.config.BookingProperties;
import mk.galeb.booking.quota.QuotaService;
import mk.galeb.booking.ticket.EmailLog;
import mk.galeb.booking.ticket.TicketMailer;
import mk.galeb.booking.ticket.TicketRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * A passenger cancels their whole booking from its page, before the deadline (docs/online-booking.md
 * §8, {@code booking.self-cancel}). The tickets are voided and the seats freed at once; the money
 * is refunded later by the office in the bank's portal (the price less the fee), which then marks
 * the order REFUNDED. Keyed by the order's public id, which only the buyer has: a ticket's QR code
 * (seen by drivers, and by anyone shown the ticket) can't cancel anything.
 */
@Service
public class SelfCancellation {

	private static final Logger log = LoggerFactory.getLogger(SelfCancellation.class);

	/**
	 * What the booking's page offers.
	 *
	 * @param open      whether it can be cancelled now (false once the deadline has passed)
	 * @param until     when cancelling closes
	 * @param refundMkd what the office refunds
	 * @param feeMkd    what is kept
	 */
	public record Offer(boolean open, Instant until, int refundMkd, int feeMkd) {
	}

	private final BookingProperties.SelfCancel policy;

	private final OrderRepository orders;

	private final TicketRepository tickets;

	private final QuotaService quota;

	private final EmailLog emails;

	private final TicketMailer mailer;

	private final LockingTransactions transactions;

	private final Clock clock;

	@Autowired
	SelfCancellation(BookingProperties properties, OrderRepository orders, TicketRepository tickets, QuotaService quota,
			EmailLog emails, TicketMailer mailer, LockingTransactions transactions, Clock clock) {
		this(properties.selfCancel(), orders, tickets, quota, emails, mailer, transactions, clock);
	}

	SelfCancellation(BookingProperties.SelfCancel policy, OrderRepository orders, TicketRepository tickets,
			QuotaService quota, EmailLog emails, TicketMailer mailer, LockingTransactions transactions, Clock clock) {
		// Also for tests, with another policy or clock
		this.policy = policy;
		this.orders = orders;
		this.tickets = tickets;
		this.quota = quota;
		this.emails = emails;
		this.mailer = mailer;
		this.transactions = transactions;
		this.clock = clock;
	}

	/**
	 * What the page offers for the order: nothing when cancelling online is off, the order has no
	 * tickets, the office cancelled the departure (it refunds in full), or a ticket was used.
	 */
	public Offer offer(OrderRepository.OrderRow order, boolean departureCancelled) {
		if (!policy.enabled() || order.status() != OrderStatus.ISSUED || departureCancelled
				|| tickets.anyCouponUsed(order.id())) {
			return null;
		}
		Instant until = deadline(order);
		int fee = fee(order.amountMkd());
		return new Offer(clock.instant().isBefore(until), until, order.amountMkd() - fee, fee);
	}

	/**
	 * Cancels the order. Doing it again answers the same.
	 *
	 * @throws BookingException {@code ORDER_NOT_FOUND}; {@code CANCEL_NOT_OFFERED} while it's off;
	 *                          {@code DEPARTURE_CANCELLED} (the office refunds those in full);
	 *                          {@code CANCEL_DEADLINE_PASSED}; {@code TICKET_USED}; or
	 *                          {@code WRONG_STATUS} for an order without tickets
	 */
	public void cancel(String publicId) {
		OrderRepository.OrderRow order = orders.findByPublicId(publicId)
			.orElseThrow(() -> new BookingException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "No such order"));
		if (!policy.enabled()) {
			throw new BookingException(HttpStatus.FORBIDDEN, "CANCEL_NOT_OFFERED", "Bookings can't be cancelled online");
		}
		int fee = fee(order.amountMkd());
		int refund = order.amountMkd() - fee;
		Long emailId = transactions.run("cancellation of order " + publicId, () -> {
			// The departure's seat lock first, as every change to its orders takes it
			if (quota.lockCancelled(order.runId(), order.travelDate())) {
				throw new BookingException(HttpStatus.CONFLICT, "DEPARTURE_CANCELLED",
						"The departure is cancelled: the ticket office refunds it");
			}
			OrderStatus status = orders.lock(order.id()).status();
			if (status == OrderStatus.REFUND_DUE) {
				return null;
			}
			if (status != OrderStatus.ISSUED) {
				throw new BookingException(HttpStatus.CONFLICT, "WRONG_STATUS", "The order has no tickets to cancel");
			}
			Instant now = clock.instant();
			if (!now.isBefore(deadline(order))) {
				throw new BookingException(HttpStatus.CONFLICT, "CANCEL_DEADLINE_PASSED",
						"Online cancelling has closed for this departure");
			}
			if (tickets.lockCouponsAnyUsed(order.id())) {
				throw new BookingException(HttpStatus.CONFLICT, "TICKET_USED", "A ticket was already used");
			}
			tickets.voidAllOf(order.id());
			if (!orders.markRefundDue(order.id(), refund)) {
				throw new IllegalStateException("Order " + publicId + " changed under its lock");
			}
			LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
			orders.insertPaymentEvent(order.id(), "passenger_cancelled", null,
					Map.of("refundMkd", refund, "feeMkd", fee), nowUtc);
			return emails.queue(order.id(), EmailLog.Kind.CANCEL_CONFIRM, nowUtc);
		});
		if (emailId != null) {
			mailer.sendSoon(emailId);
			log.info("Order {} cancelled by the passenger: {} MKD to refund ({} kept)", publicId, refund, fee);
		}
	}

	/** When cancelling closes: the deadline before the departure from Ohrid, in Skopje time */
	private Instant deadline(OrderRepository.OrderRow order) {
		return SkopjeTime.at(order.travelDate(), LocalTime.parse(order.departureTime()))
			.minus(policy.deadline())
			.toInstant();
	}

	/** The fee, rounded to whole denars (half up) */
	int fee(int amountMkd) {
		return BigDecimal.valueOf((long) amountMkd * policy.feePercent())
			.divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP)
			.intValueExact();
	}

}
