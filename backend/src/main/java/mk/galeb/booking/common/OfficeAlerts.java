package mk.galeb.booking.common;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import jakarta.annotation.PreDestroy;
import mk.galeb.booking.config.BookingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * Emails the office about what needs a person: paid orders to review, failing reconciliation.
 * Sent in the background, so a slow mail server never holds up a customer or a job; a failed
 * alert is logged (and the situation stays visible in the admin).
 */
@Component
public class OfficeAlerts {

	private static final Logger log = LoggerFactory.getLogger(OfficeAlerts.class);

	/** Repeating alerts (e.g. the bank's status API is down) go out at most this often */
	static final Duration REPEAT_AFTER = Duration.ofHours(1);

	private final JavaMailSender mailSender;

	private final BookingProperties properties;

	private final Clock clock;

	private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

	private final Map<String, Instant> lastSent = new ConcurrentHashMap<>();

	public OfficeAlerts(JavaMailSender mailSender, BookingProperties properties, Clock clock) {
		this.mailSender = mailSender;
		this.properties = properties;
		this.clock = clock;
	}

	/** A paid order the office has to look at (refund, add a seat, check the amount…) */
	public void orderNeedsReview(String publicId, String trip, int amountMkd, String email, String phone,
			String gatewayOrderId, String gatewayRef, String reason) {
		send("Online booking: order " + publicId + " needs review", """
				A paid online order needs the office's attention.

				Reason:   %s
				Order:    %s
				Trip:     %s
				Amount:   %d MKD
				Customer: %s, %s
				Bank order id:  %s
				Bank reference: %s
				""".formatted(reason, publicId, trip, amountMkd, email, phone, gatewayOrderId,
				gatewayRef == null ? "-" : gatewayRef));
	}

	/** An order the office was alerted about settled itself (e.g. a late payment fitted after all) */
	public void reviewResolved(String publicId, String outcome) {
		send("Online booking: order " + publicId + " resolved", """
				An order you were alerted about no longer needs review.

				Order:   %s
				Outcome: %s
				""".formatted(publicId, outcome));
	}

	/** A paid order's tickets could not be emailed, after every retry */
	public void ticketEmailFailed(String publicId, String email, int attempts, String error) {
		send("Online booking: tickets of order " + publicId + " not emailed", """
				The tickets of a paid order could not be emailed after %d attempts.
				The customer can still see them on the website's result page.
				Check the address and resend them from the admin, or send them by hand.

				Order:    %s
				Customer: %s
				Error:    %s
				""".formatted(attempts, publicId, email, error));
	}

	/**
	 * The confirmation of a passenger's own cancellation could not be emailed. The booking is
	 * cancelled and the refund still due either way.
	 */
	public void cancelConfirmEmailFailed(String publicId, String email, int attempts, String error) {
		send("Online booking: cancellation of order " + publicId + " not confirmed by email", """
				A passenger cancelled their booking online, but the email confirming it could not be sent
				after %d attempts. The booking is cancelled and its tickets void; the refund is still to
				be made in the bank portal. Tell the passenger if they ask.

				Order:    %s
				Customer: %s
				Error:    %s
				""".formatted(attempts, publicId, email, error));
	}

	/**
	 * A passenger could not be told by email that their departure is cancelled: someone must call
	 * them before they go to the bus station.
	 */
	public void cancellationEmailFailed(String publicId, String trip, String email, String phone, int attempts,
			String error) {
		send("Online booking: passenger of order " + publicId + " NOT told of the cancellation", """
				The email saying the departure is cancelled could not be sent after %d attempts.
				Call the passenger: they may still go to the bus station.

				Order:     %s
				Departure: %s
				Customer:  %s, %s
				Error:     %s
				""".formatted(attempts, publicId, trip, email, phone, error));
	}

	/**
	 * Ticket emails keep failing, whichever order they're for: the mail server or its account is
	 * likely the problem. Sent at most hourly while it lasts (and may itself fail to go out: the
	 * server log has it either way).
	 */
	public void ticketEmailsFailing(int inARow, String lastError) {
		sendAtMostHourly("ticket-emails", "Online booking: ticket emails are failing", """
				%d different ticket emails failed in a row. They are tried again, but check the mail
				server and the tickets@ mailbox (password, quota).

				Last error: %s
				""".formatted(inARow, lastError));
	}

	/** The morning report (see DailyReport) */
	public void dailyReport(String subject, String text) {
		send(subject, text);
	}

	/** Status checks with the bank failed; sent at most hourly while it lasts */
	public void reconciliationFailed(int failed, int checked) {
		sendAtMostHourly("reconciliation", "Online booking: payment status checks are failing", """
				%d of %d payment status checks with the bank failed in the last run.
				Those orders stay PENDING and are checked again. See the server log for details.
				""".formatted(failed, checked));
	}

	private void sendAtMostHourly(String key, String subject, String text) {
		Instant now = clock.instant();
		Instant previous = lastSent.get(key);
		if (previous != null && previous.plus(REPEAT_AFTER).isAfter(now)) {
			log.info("Alert '{}' not repeated (last sent {})", subject, previous);
			return;
		}
		lastSent.put(key, now);
		send(subject, text);
	}

	void send(String subject, String text) {
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom(properties.mailFrom());
		message.setTo(properties.officeAlertEmail());
		message.setSubject(subject);
		message.setText(text);
		log.warn("Office alert: {}", subject);
		executor.execute(() -> {
			try {
				mailSender.send(message);
			}
			catch (MailException e) {
				log.error("Office alert '{}' could not be sent", subject, e);
			}
		});
	}

	@PreDestroy
	void shutdown() {
		executor.close();
	}

}
