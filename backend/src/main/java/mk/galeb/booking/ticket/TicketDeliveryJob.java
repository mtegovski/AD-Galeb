package mk.galeb.booking.ticket;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import mk.galeb.booking.order.OrderRepository;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Catches up on ticket delivery: issues paid orders left without tickets (the app stopped between
 * the payment and the issuing), and sends ticket emails that are due (retries, and any whose
 * background send never ran).
 */
@Component
public class TicketDeliveryJob {

	private static final Logger log = LoggerFactory.getLogger(TicketDeliveryJob.class);

	/** Issuing normally follows the payment at once; only orders paid longer ago are caught up */
	static final Duration ISSUE_AFTER = Duration.ofMinutes(1);

	static final int BATCH_SIZE = 20;

	private final OrderRepository orders;

	private final TicketIssuer issuer;

	private final EmailLog emails;

	private final TicketMailer mailer;

	private final Clock clock;

	TicketDeliveryJob(OrderRepository orders, TicketIssuer issuer, EmailLog emails, TicketMailer mailer, Clock clock) {
		this.orders = orders;
		this.issuer = issuer;
		this.emails = emails;
		this.mailer = mailer;
		this.clock = clock;
	}

	/** What one run did */
	public record Summary(int issued, int emailed, int failed) {
	}

	/** Every minute, on one instance at a time; a batch of sends at the mail timeouts fits the lock */
	@Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT45S")
	@SchedulerLock(name = "ticket-delivery", lockAtMostFor = "PT15M", lockAtLeastFor = "PT20S")
	public void scheduledRun() {
		run();
	}

	/** One run (also called directly by tests) */
	public Summary run() {
		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
		int issued = 0;
		int emailed = 0;
		int failed = 0;
		for (long orderId : orders.paidBefore(now.minus(ISSUE_AFTER), BATCH_SIZE)) {
			try {
				if (issuer.issue(orderId)) {
					issued++;
					log.warn("Order #{} was paid but had no tickets; issued them now", orderId);
				}
			}
			catch (RuntimeException e) {
				failed++;
				log.error("Tickets for order #{} could not be issued", orderId, e);
			}
		}
		for (long emailId : emails.due(now, BATCH_SIZE)) {
			try {
				if (mailer.deliver(emailId)) {
					emailed++;
				}
			}
			catch (RuntimeException e) {
				failed++;
				log.error("Ticket email {} could not be handled", emailId, e);
			}
		}
		return new Summary(issued, emailed, failed);
	}

}
