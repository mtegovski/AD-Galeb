package mk.galeb.booking.staff.admin;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import mk.galeb.booking.common.OfficeAlerts;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.order.DepartureCancellations;
import mk.galeb.booking.quota.QuotaService;
import mk.galeb.booking.staff.StaffTime;
import mk.galeb.booking.staff.scan.StaffRuns;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The office's morning email (docs/online-booking.md §18), at 06:00 North Macedonia time: today's
 * departures with the seats sold online, yesterday's payments, refunds and rebookings, the
 * cancelled departures whose orders are still to settle, and the orders waiting for review.
 */
@Component
public class DailyReport {

	private final JdbcClient jdbc;

	private final StaffRuns runs;

	private final QuotaService quota;

	private final DepartureCancellations cancellations;

	private final OfficeAlerts alerts;

	private final Clock clock;

	/** How far back the report looks for cancelled departures with orders still to settle */
	static final int CANCELLED_DAYS_BACK = 60;

	DailyReport(JdbcClient jdbc, StaffRuns runs, QuotaService quota, DepartureCancellations cancellations,
			OfficeAlerts alerts, Clock clock) {
		this.jdbc = jdbc;
		this.runs = runs;
		this.quota = quota;
		this.cancellations = cancellations;
		this.alerts = alerts;
		this.clock = clock;
	}

	@Scheduled(cron = "0 0 6 * * *", zone = "Europe/Skopje")
	@SchedulerLock(name = "daily-report", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1M")
	public void scheduledRun() {
		send(SkopjeTime.today(clock));
	}

	/** Builds and sends the report for {@code day} (also called directly by tests) */
	public String send(LocalDate day) {
		String text = text(day);
		alerts.dailyReport("Online booking: report for " + day, text);
		return text;
	}

	String text(LocalDate day) {
		StringBuilder report = new StringBuilder();
		report.append("Online booking, ").append(day).append("\n\n");

		report.append("Today's departures from Ohrid (seats taken online / online seats):\n");
		for (StaffRuns.RunChoice run : runs.on(day)) {
			if (!run.fromOhrid()) {
				continue;
			}
			QuotaService.DepartureSeats seats = quota.seats(run.id(), day);
			report.append("  ").append(run.label()).append(": ").append(seats.taken()).append(" / ").append(seats.capacity());
			if (seats.cancelled()) {
				report.append(", CANCELLED");
			}
			else if (seats.salesClosed()) {
				report.append(", online sales closed");
			}
			report.append('\n');
		}

		LocalDateTime from = StaffTime.startOfDayUtc(day.minusDays(1));
		LocalDateTime to = StaffTime.startOfDayUtc(day);
		Totals paid = jdbc.sql("""
				SELECT COUNT(*) AS orders, COALESCE(SUM(amount_mkd), 0) AS amount FROM orders
				 WHERE paid_at >= ? AND paid_at < ?""")
			.params(from, to)
			.query((rs, row) -> new Totals(rs.getInt("orders"), rs.getLong("amount")))
			.single();
		Totals refunded = jdbc.sql("""
				SELECT COUNT(DISTINCT o.id) AS orders, COALESCE(SUM(COALESCE(o.refund_due_mkd, o.amount_mkd)), 0) AS amount
				  FROM orders o
				 WHERE o.status = 'REFUNDED' AND EXISTS (
				       SELECT 1 FROM payment_events e
				        WHERE e.order_id = o.id AND e.kind = 'refund' AND e.created_at >= ? AND e.created_at < ?)""")
			.params(from, to)
			.query((rs, row) -> new Totals(rs.getInt("orders"), rs.getLong("amount")))
			.single();
		report.append("\nYesterday (").append(day.minusDays(1)).append("):\n");
		report.append("  Paid: ").append(paid.orders()).append(" orders, ").append(paid.amount()).append(" MKD\n");
		report.append("  Marked refunded: ").append(refunded.orders()).append(" orders, ").append(refunded.amount())
			.append(" MKD\n");
		Totals rebooked = jdbc.sql("""
				SELECT COUNT(DISTINCT o.id) AS orders, COALESCE(SUM(o.amount_mkd), 0) AS amount
				  FROM orders o
				 WHERE o.status = 'REBOOKED' AND EXISTS (
				       SELECT 1 FROM payment_events e
				        WHERE e.order_id = o.id AND e.kind = 'rebooked' AND e.created_at >= ? AND e.created_at < ?)""")
			.params(from, to)
			.query((rs, row) -> new Totals(rs.getInt("orders"), rs.getLong("amount")))
			.single();
		if (rebooked.orders() > 0) {
			report.append("  Rebooked at the ticket office: ").append(rebooked.orders()).append(" orders, ")
				.append(rebooked.amount()).append(" MKD\n");
		}

		StringBuilder open = new StringBuilder();
		for (QuotaService.CancelledDeparture run : quota.cancelledFrom(day.minusDays(CANCELLED_DAYS_BACK))) {
			DepartureCancellations.Summary orders = cancellations.summary(run.runId(), run.date());
			if (orders.unsettled() == 0) {
				continue;
			}
			open.append("  ").append(run.runId()).append(' ').append(run.date()).append(": ")
				.append(orders.unsettled()).append(" to refund or rebook");
			if (orders.toNotify() > 0) {
				open.append(", ").append(orders.toNotify()).append(" NOT YET TOLD (Departures page: notify)");
			}
			open.append('\n');
		}
		if (!open.isEmpty()) {
			report.append("\nCancelled departures with paid orders still to settle:\n").append(open);
		}

		List<String> review = jdbc.sql("""
				SELECT CONCAT(gateway_order_id, ' (', run_id, ' ', travel_date, '): ', COALESCE(review_reason, '-'))
				  FROM orders WHERE status = 'NEEDS_REVIEW' ORDER BY created_at""")
			.query(String.class)
			.list();
		report.append("\nOrders waiting for review: ").append(review.size()).append('\n');
		review.forEach(line -> report.append("  ").append(line).append('\n'));

		// Cancelled online by the passenger: the refund is the office's to make in the bank's portal
		List<String> refundsDue = jdbc.sql("""
				SELECT o.gateway_order_id, o.run_id, o.travel_date, o.refund_due_mkd, MIN(e.created_at) AS cancelled_at
				  FROM orders o JOIN payment_events e ON e.order_id = o.id AND e.kind = 'passenger_cancelled'
				 WHERE o.status = 'REFUND_DUE'
				 GROUP BY o.id, o.gateway_order_id, o.run_id, o.travel_date, o.refund_due_mkd
				 ORDER BY cancelled_at""")
			.query((rs, row) -> rs.getString("gateway_order_id") + " (" + rs.getString("run_id") + " "
					+ rs.getObject("travel_date", LocalDate.class) + "): " + rs.getInt("refund_due_mkd")
					+ " MKD, cancelled " + rs.getObject("cancelled_at", LocalDateTime.class)
						.atOffset(ZoneOffset.UTC)
						.atZoneSameInstant(SkopjeTime.ZONE)
						.toLocalDate())
			.list();
		if (!refundsDue.isEmpty()) {
			report.append("\nCancelled by the passenger online, refund still to make in the bank portal: ")
				.append(refundsDue.size()).append("\n");
			refundsDue.forEach(line -> report.append("  ").append(line).append('\n'));
		}

		// Every late-arriving scan, by who made it: an account with many more than the others is worth a look
		List<String> offlineByUser = jdbc.sql("""
				SELECT CONCAT(u.username, ' ', COUNT(*))
				  FROM offline_scans s JOIN staff_users u ON u.id = s.staff_user_id
				 WHERE s.received_at >= ? AND s.received_at < ?
				 GROUP BY u.username ORDER BY COUNT(*) DESC, u.username""")
			.params(from, to)
			.query(String.class)
			.list();
		if (!offlineByUser.isEmpty()) {
			int total = offlineByUser.stream().mapToInt(line -> Integer.parseInt(line.substring(line.lastIndexOf(' ') + 1))).sum();
			report.append("\nScanned without a connection, recorded later: ").append(total)
				.append(" (").append(String.join(", ", offlineByUser)).append(")\n");
		}

		List<String> refusedOffline = jdbc.sql("""
				SELECT CONCAT(COALESCE(s.ticket_no, 'unknown code'), ' on ', s.run_id, ' ', s.travel_date, ': ', s.result,
				              ' (', u.username, ')')
				  FROM offline_scans s JOIN staff_users u ON u.id = s.staff_user_id
				 WHERE s.result <> 'VALID' AND s.received_at >= ? AND s.received_at < ?
				 ORDER BY s.scanned_at""")
			.params(from, to)
			.query(String.class)
			.list();
		if (!refusedOffline.isEmpty()) {
			report.append("\nScanned without a connection, refused when it reached the server: ")
				.append(refusedOffline.size()).append(" (the passenger may have ridden)\n");
			refusedOffline.forEach(line -> report.append("  ").append(line).append('\n'));
		}

		int failedEmails = jdbc.sql("SELECT COUNT(*) FROM email_log WHERE status = 'FAILED' AND updated_at >= ?")
			.param(from)
			.query(Integer.class)
			.single();
		if (failedEmails > 0) {
			report.append("\nEmails that failed since yesterday: ").append(failedEmails)
				.append(" (see the order pages: resend tickets, or call about a cancellation)\n");
		}
		report.append("\nDetails: the staff pages, Orders and Departures.\n");
		return report.toString();
	}

	private record Totals(int orders, long amount) {
	}

}
