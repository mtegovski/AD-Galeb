package mk.galeb.booking.staff.admin;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import mk.galeb.booking.common.OfficeAlerts;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.quota.QuotaService;
import mk.galeb.booking.staff.StaffTime;
import mk.galeb.booking.staff.scan.StaffRuns;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The office's morning email (docs/online-booking.md §18), at 06:00 North Macedonia time: today's
 * departures with the seats sold online, yesterday's payments and refunds, and the orders waiting
 * for review.
 */
@Component
public class DailyReport {

	private final JdbcClient jdbc;

	private final StaffRuns runs;

	private final QuotaService quota;

	private final OfficeAlerts alerts;

	private final Clock clock;

	DailyReport(JdbcClient jdbc, StaffRuns runs, QuotaService quota, OfficeAlerts alerts, Clock clock) {
		this.jdbc = jdbc;
		this.runs = runs;
		this.quota = quota;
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
			if (seats.salesClosed()) {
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
				SELECT COUNT(DISTINCT o.id) AS orders, COALESCE(SUM(o.amount_mkd), 0) AS amount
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

		List<String> review = jdbc.sql("""
				SELECT CONCAT(gateway_order_id, ' (', run_id, ' ', travel_date, '): ', COALESCE(review_reason, '-'))
				  FROM orders WHERE status = 'NEEDS_REVIEW' ORDER BY created_at""")
			.query(String.class)
			.list();
		report.append("\nOrders waiting for review: ").append(review.size()).append('\n');
		review.forEach(line -> report.append("  ").append(line).append('\n'));

		int failedEmails = jdbc.sql("SELECT COUNT(*) FROM email_log WHERE status = 'FAILED' AND updated_at >= ?")
			.param(from)
			.query(Integer.class)
			.single();
		if (failedEmails > 0) {
			report.append("\nTicket emails that failed since yesterday: ").append(failedEmails)
				.append(" (resend them from the order page)\n");
		}
		report.append("\nDetails: the staff pages, Orders and Departures.\n");
		return report.toString();
	}

	private record Totals(int orders, long amount) {
	}

}
