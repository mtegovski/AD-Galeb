package mk.galeb.booking.order;

import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The orders of one departure, as a cancellation sees them. */
@Repository
class CancellationRepository {

	/** Paid, and not yet refunded or rebooked: the money is still to be settled with the passenger */
	private static final String UNSETTLED = "(o.status IN ('PAID', 'ISSUED') OR (o.status = 'NEEDS_REVIEW' AND o.paid_at IS NOT NULL))";

	private final JdbcClient jdbc;

	CancellationRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Unsettled orders whose passenger hasn't been told yet: no cancellation email sent or on its
	 * way (one that failed is tried again). Call with the departure locked.
	 */
	List<Long> toNotify(String runId, LocalDate date) {
		return jdbc.sql("""
				SELECT o.id FROM orders o
				 WHERE o.run_id = ? AND o.travel_date = ? AND %s
				   AND NOT EXISTS (SELECT 1 FROM email_log e
				                    WHERE e.order_id = o.id AND e.kind = 'cancellation' AND e.status IN ('QUEUED', 'SENT'))
				 ORDER BY o.id""".formatted(UNSETTLED))
			.params(runId, date)
			.query(Long.class)
			.list();
	}

	/** Whether any passenger of the departure was sent (or is being sent) the cancellation email */
	boolean anyNotified(String runId, LocalDate date) {
		return jdbc.sql("""
				SELECT COUNT(*) FROM email_log e JOIN orders o ON o.id = e.order_id
				 WHERE o.run_id = ? AND o.travel_date = ? AND e.kind = 'cancellation'""")
			.params(runId, date)
			.query(Integer.class)
			.single() > 0;
	}

	/** Counts for the departures page; see {@link DepartureCancellations.Summary} */
	DepartureCancellations.Summary summary(String runId, LocalDate date) {
		return jdbc.sql("""
				SELECT
				  COALESCE(SUM(%1$s), 0) AS unsettled,
				  COALESCE(SUM(o.status IN ('REFUNDED', 'REBOOKED')), 0) AS settled,
				  COALESCE(SUM(%1$s AND NOT EXISTS (SELECT 1 FROM email_log e WHERE e.order_id = o.id
				    AND e.kind = 'cancellation' AND e.status IN ('QUEUED', 'SENT'))), 0) AS to_notify,
				  COALESCE(SUM(EXISTS (SELECT 1 FROM email_log e WHERE e.order_id = o.id
				    AND e.kind = 'cancellation' AND e.status = 'SENT')), 0) AS notified,
				  COALESCE(SUM(o.status = 'PENDING' OR (o.status = 'NEEDS_REVIEW' AND o.paid_at IS NULL)), 0) AS unpaid_open,
				  COALESCE(SUM(EXISTS (SELECT 1 FROM email_log e WHERE e.order_id = o.id
				    AND e.kind = 'cancellation')), 0) AS emailed
				  FROM orders o
				 WHERE o.run_id = ? AND o.travel_date = ?""".formatted(UNSETTLED))
			.params(runId, date)
			.query((rs, row) -> new DepartureCancellations.Summary(rs.getInt("unsettled"), rs.getInt("settled"),
					rs.getInt("to_notify"), rs.getInt("notified"), rs.getInt("unpaid_open"), rs.getInt("emailed")))
			.single();
	}

}
