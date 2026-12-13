package mk.galeb.booking.quota;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The {@code run_quota} table and the count of seats taken by orders. */
@Repository
class QuotaRepository {

	private final JdbcClient jdbc;

	QuotaRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** @param cancelledAt UTC; null unless the office cancelled the departure */
	record QuotaRow(int capacity, boolean salesClosed, LocalDateTime cancelledAt, String cancelledBy) {

		QuotaRow(int capacity) {
			this(capacity, false, null, null);
		}

		boolean cancelled() {
			return cancelledAt != null;
		}

	}

	private static final String COLUMNS = "capacity, sales_closed, cancelled_at, cancelled_by";

	private static QuotaRow row(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
		return new QuotaRow(rs.getInt("capacity"), rs.getBoolean("sales_closed"),
				rs.getObject("cancelled_at", LocalDateTime.class), rs.getString("cancelled_by"));
	}

	Optional<QuotaRow> find(String runId, LocalDate date) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM run_quota WHERE run_id = ? AND travel_date = ?")
			.params(runId, date)
			.query(QuotaRepository::row)
			.optional();
	}

	/**
	 * Creates the departure's quota row if missing, and locks it exclusively either way until the
	 * transaction ends. {@code ON DUPLICATE KEY UPDATE} takes an exclusive lock on an existing row,
	 * unlike {@code INSERT IGNORE}, whose shared lock deadlocks when several buyers upgrade it.
	 */
	QuotaRow lock(String runId, LocalDate date, int defaultCapacity) {
		jdbc.sql("""
				INSERT INTO run_quota (run_id, travel_date, capacity) VALUES (?, ?, ?)
				ON DUPLICATE KEY UPDATE capacity = capacity""")
			.params(runId, date, defaultCapacity)
			.update();
		return jdbc.sql("SELECT " + COLUMNS + " FROM run_quota WHERE run_id = ? AND travel_date = ? FOR UPDATE")
			.params(runId, date)
			.query(QuotaRepository::row)
			.single();
	}

	/**
	 * Sets the departure's online seats and whether its online sales are closed. A cancelled
	 * departure's sales stay closed whatever is asked.
	 */
	void save(String runId, LocalDate date, int capacity, boolean salesClosed) {
		jdbc.sql("""
				INSERT INTO run_quota (run_id, travel_date, capacity, sales_closed) VALUES (?, ?, ?, ?) AS new
				ON DUPLICATE KEY UPDATE capacity = new.capacity,
				  sales_closed = new.sales_closed OR run_quota.cancelled_at IS NOT NULL""")
			.params(runId, date, capacity, salesClosed)
			.update();
	}

	/** Marks the (locked) departure cancelled, which also closes its online sales */
	void cancel(String runId, LocalDate date, String by, LocalDateTime nowUtc) {
		jdbc.sql("""
				UPDATE run_quota SET sales_closed = TRUE, cancelled_at = ?, cancelled_by = ?
				 WHERE run_id = ? AND travel_date = ?""")
			.params(nowUtc, by, runId, date)
			.update();
	}

	/** Takes the cancellation back; online sales stay closed until the office opens them */
	void restore(String runId, LocalDate date) {
		jdbc.sql("UPDATE run_quota SET cancelled_at = NULL, cancelled_by = NULL WHERE run_id = ? AND travel_date = ?")
			.params(runId, date)
			.update();
	}

	record CancelledRun(String runId, LocalDate date) {
	}

	/** Cancelled departures on or after {@code from}, earliest first */
	List<CancelledRun> cancelledFrom(LocalDate from) {
		return jdbc.sql("""
				SELECT run_id, travel_date FROM run_quota
				 WHERE cancelled_at IS NOT NULL AND travel_date >= ? ORDER BY travel_date, run_id""")
			.param(from)
			.query((rs, row) -> new CancelledRun(rs.getString("run_id"), rs.getObject("travel_date", LocalDate.class)))
			.list();
	}

	/**
	 * Seats taken on the departure: passengers of paid orders (also those in review with a payment;
	 * not those in review that were never paid), and of orders still being paid whose hold hasn't
	 * expired at {@code nowUtc}.
	 */
	int seatsTaken(String runId, LocalDate date, LocalDateTime nowUtc) {
		return seatsTakenExcept(runId, date, nowUtc, 0);
	}

	/** {@link #seatsTaken}, leaving out the seats of order {@code orderId} */
	int seatsTakenExcept(String runId, LocalDate date, LocalDateTime nowUtc, long orderId) {
		return jdbc.sql("""
				SELECT COUNT(*)
				  FROM order_passengers p
				  JOIN orders o ON o.id = p.order_id
				 WHERE o.run_id = ? AND o.travel_date = ? AND o.id <> ?
				   AND (o.status IN ('PAID', 'ISSUED')
				        OR (o.status = 'NEEDS_REVIEW' AND o.paid_at IS NOT NULL)
				        OR (o.status = 'PENDING' AND o.held_until > ?))""")
			.params(runId, date, orderId, nowUtc)
			.query(Integer.class)
			.single();
	}

}
