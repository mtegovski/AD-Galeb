package mk.galeb.booking.order;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.LockingTransactions;
import mk.galeb.booking.quota.QuotaService;
import mk.galeb.booking.ticket.EmailLog;
import mk.galeb.booking.ticket.TicketMailer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A departure from Ohrid that won't run (docs/online-booking.md §18), in two steps:
 * <ol>
 * <li>{@link #cancel}: online sales close and stay closed, and a payment that still arrives goes
 * to review instead of getting tickets. Can be taken back ({@link #restore}) until a passenger
 * has been told.</li>
 * <li>{@link #notifyPassengers}: every paid order not yet refunded or rebooked gets one email, in
 * its language, saying the departure is cancelled and that the ticket office arranges a refund or
 * another departure. Pressing it again only reaches orders whose email failed. A payment that
 * arrives after this step is emailed by itself ({@link #tellLatePayer}).</li>
 * </ol>
 * Each order is then settled one by one at the ticket office: refunded ({@link OrderAdmin#refund})
 * or rebooked ({@link OrderAdmin#rebook}). Each step holds the departure's seat lock, the lock
 * payments take first, so a payment lands either before the cancellation (and is notified) or
 * after it (and goes to review).
 */
@Service
public class DepartureCancellations {

	private static final Logger log = LoggerFactory.getLogger(DepartureCancellations.class);

	private final CancellationRepository repository;

	private final QuotaService quota;

	private final EmailLog emails;

	private final TicketMailer mailer;

	private final LockingTransactions transactions;

	private final Clock clock;

	DepartureCancellations(CancellationRepository repository, QuotaService quota, EmailLog emails, TicketMailer mailer,
			LockingTransactions transactions, Clock clock) {
		this.repository = repository;
		this.quota = quota;
		this.emails = emails;
		this.mailer = mailer;
		this.transactions = transactions;
		this.clock = clock;
	}

	/**
	 * Where a departure's orders stand.
	 *
	 * @param unsettled  paid and not yet refunded or rebooked
	 * @param settled    refunded or rebooked
	 * @param toNotify   unsettled and not yet sent the cancellation email (or it failed)
	 * @param notified   sent the cancellation email
	 * @param unpaidOpen still being paid, or in review without a payment: no email; if they pay,
	 *                   they go to review
	 * @param emailed    orders with any cancellation email, sent, waiting or failed: once there is
	 *                   one, the cancellation can't be taken back
	 */
	public record Summary(int unsettled, int settled, int toNotify, int notified, int unpaidOpen, int emailed) {

		public boolean canRestore() {
			return emailed == 0;
		}

	}

	/**
	 * @throws BookingException {@code ALREADY_CANCELLED}
	 */
	public void cancel(String runId, LocalDate date, String staff) {
		transactions.run("cancel departure " + runId + " " + date, () -> {
			if (quota.lockCancelled(runId, date)) {
				throw new BookingException(HttpStatus.CONFLICT, "ALREADY_CANCELLED", "The departure is already cancelled");
			}
			quota.markCancelled(runId, date, staff);
			return null;
		});
		log.warn("Departure {} {} cancelled by {}", runId, date, staff);
	}

	/**
	 * Takes the cancellation back. Online sales stay closed until the office opens them.
	 *
	 * @throws BookingException {@code NOT_CANCELLED}, or {@code PASSENGERS_NOTIFIED} once any
	 *                          passenger was sent the cancellation email
	 */
	public void restore(String runId, LocalDate date, String staff) {
		transactions.run("restore departure " + runId + " " + date, () -> {
			if (!quota.lockCancelled(runId, date)) {
				throw notCancelled();
			}
			if (repository.anyNotified(runId, date)) {
				throw new BookingException(HttpStatus.CONFLICT, "PASSENGERS_NOTIFIED",
						"Passengers were already told the departure is cancelled");
			}
			quota.clearCancelled(runId, date);
			return null;
		});
		log.warn("Cancellation of departure {} {} taken back by {}", runId, date, staff);
	}

	/**
	 * Emails the cancellation to every unsettled order of the cancelled departure not told yet.
	 *
	 * @return how many emails were queued
	 * @throws BookingException {@code NOT_CANCELLED}
	 */
	public int notifyPassengers(String runId, LocalDate date, String staff) {
		List<Long> queued = transactions.run("notify passengers of " + runId + " " + date, () -> {
			if (!quota.lockCancelled(runId, date)) {
				throw notCancelled();
			}
			LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
			List<Long> ids = new ArrayList<>();
			for (long orderId : repository.toNotify(runId, date)) {
				ids.add(emails.queue(orderId, EmailLog.Kind.CANCELLATION, now));
			}
			return ids;
		});
		queued.forEach(mailer::sendSoon);
		log.warn("Cancellation of {} {} emailed to {} order(s) by {}", runId, date, queued.size(), staff);
		return queued.size();
	}

	/**
	 * A payment for the cancelled departure arrived after its passengers were told: this order is
	 * told too, without waiting for the office. Call in the payment's transaction, which holds the
	 * departure's seat lock, and send the email after it commits.
	 *
	 * @return the queued email's id, or null when the passengers haven't been told yet (the office's
	 *         notify step will include this order)
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public Long tellLatePayer(long orderId, String runId, LocalDate date) {
		if (!repository.anyNotified(runId, date)) {
			return null;
		}
		return emails.queue(orderId, EmailLog.Kind.CANCELLATION,
				LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
	}

	/** Sends an email {@link #tellLatePayer} queued, once its transaction has committed */
	public void send(long emailId) {
		mailer.sendSoon(emailId);
	}

	public Summary summary(String runId, LocalDate date) {
		return repository.summary(runId, date);
	}

	private static BookingException notCancelled() {
		return new BookingException(HttpStatus.CONFLICT, "NOT_CANCELLED", "The departure isn't cancelled");
	}

}
