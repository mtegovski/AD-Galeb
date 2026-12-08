package mk.galeb.booking.order;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import mk.galeb.booking.common.OfficeAlerts;
import mk.galeb.booking.config.BookingProperties;
import mk.galeb.booking.payment.GatewayStatusReport;
import mk.galeb.booking.payment.PaymentGateway;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Asks the bank about orders still PENDING some minutes after they were made: the customer may
 * have paid and closed the tab, so the return never came. Only a definite answer changes an
 * order; if the bank can't be asked, the order stays PENDING and is asked again next time.
 * <ul>
 * <li>APPROVED: applied like a return (PAID, or NEEDS_REVIEW)</li>
 * <li>DECLINED: FAILED</li>
 * <li>NOT_FOUND, past {@code give-up-after}: EXPIRED (the customer never paid)</li>
 * <li>PENDING, past {@code give-up-after}: NEEDS_REVIEW (never EXPIRED: it may still be paid)</li>
 * </ul>
 */
@Component
public class ReconciliationJob {

	private static final Logger log = LoggerFactory.getLogger(ReconciliationJob.class);

	private final PaymentGateway gateway;

	private final OrderRepository orders;

	private final PaymentResults payments;

	private final OfficeAlerts alerts;

	private final BookingProperties.Reconciliation settings;

	private final Clock clock;

	ReconciliationJob(PaymentGateway gateway, OrderRepository orders, PaymentResults payments, OfficeAlerts alerts,
			BookingProperties properties, Clock clock) {
		this.gateway = gateway;
		this.orders = orders;
		this.payments = payments;
		this.alerts = alerts;
		this.settings = properties.reconciliation();
		this.clock = clock;
	}

	/**
	 * Every 2 minutes, on one instance at a time. lockAtMostFor covers a full batch of status calls
	 * at their timeout (50 × 10 s), with room to spare.
	 */
	@Scheduled(fixedDelayString = "PT2M", initialDelayString = "PT1M")
	@SchedulerLock(name = "payment-reconciliation", lockAtMostFor = "PT15M", lockAtLeastFor = "PT30S")
	public void scheduledRun() {
		reconcile();
	}

	/** One run; returns what it did (also called directly by tests) */
	public Summary reconcile() {
		Instant now = clock.instant();
		List<OrderRepository.OrderRow> due = orders.pendingCreatedBefore(utc(now.minus(settings.checkAfter())),
				settings.batchSize());
		Summary summary = new Summary();
		for (OrderRepository.OrderRow order : due) {
			try {
				check(order, now, summary);
			}
			catch (RuntimeException e) {
				summary.failed++;
				log.error("Status check of order {} failed; it stays PENDING", order.publicId(), e);
			}
		}
		if (summary.failed > 0) {
			alerts.reconciliationFailed(summary.failed, due.size());
		}
		if (!due.isEmpty()) {
			log.info("Reconciliation: {} checked, {}", due.size(), summary);
		}
		return summary;
	}

	private void check(OrderRepository.OrderRow order, Instant now, Summary summary) {
		GatewayStatusReport report = gateway.queryStatus(order.gatewayOrderId());

		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("status", report.status().name());
		payload.put("amountMinor", report.amountMinor());
		payload.put("currency", report.currency());
		payload.put("reference", report.reference());
		orders.insertPaymentEvent(order.id(), "status_check", null, payload, utc(now));

		boolean givenUp = order.createdAt().isBefore(utc(now.minus(settings.giveUpAfter())));
		switch (report.status()) {
			case APPROVED -> {
				OrderStatus status = payments.applyApproved(order, report.amountMinor(), report.currency(),
						report.reference(), "status check");
				if (status == OrderStatus.PAID) {
					summary.paid++;
				}
				else if (status == OrderStatus.NEEDS_REVIEW) {
					summary.review++;
				}
			}
			case DECLINED -> {
				if (payments.applyDeclined(order, "status check") == OrderStatus.FAILED) {
					summary.failedPayments++;
				}
			}
			case NOT_FOUND -> {
				if (givenUp && payments.expire(order)) {
					summary.expired++;
				}
			}
			case PENDING -> {
				if (givenUp && payments.sendToReview(order,
						"The bank still reports the payment as pending " + settings.giveUpAfter().toMinutes()
								+ " minutes after the order")) {
					summary.review++;
				}
			}
		}
	}

	private static LocalDateTime utc(Instant instant) {
		return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	/** Counts of one run */
	public static final class Summary {

		public int paid;

		public int review;

		public int failedPayments;

		public int expired;

		/** Checks that couldn't be made (the bank unreachable…) */
		public int failed;

		@Override
		public String toString() {
			return "%d paid, %d to review, %d declined, %d expired, %d failed".formatted(paid, review,
					failedPayments, expired, failed);
		}

	}

}
