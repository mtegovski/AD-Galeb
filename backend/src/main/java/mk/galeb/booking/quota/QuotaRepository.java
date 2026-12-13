package mk.galeb.booking.quota;

import java.time.LocalDate;
import java.time.LocalDateTime;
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

	record QuotaRow(int capacity, boolean salesClosed) {
	}

	Optional<QuotaRow> find(String runId, LocalDate date) {
		return jdbc.sql("SELECT capacity, sales_closed FROM run_quota WHERE run_id = ? AND travel_date = ?")
			.params(runId, date)
			.query((rs, row) -> new QuotaRow(rs.getInt("capacity"), rs.getBoolean("sales_closed")))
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
		return jdbc.sql("SELECT capacity, sales_closed FROM run_quota WHERE run_id = ? AND travel_date = ? FOR UPDATE")
			.params(runId, date)
			.query((rs, row) -> new QuotaRow(rs.getInt("capacity"), rs.getBoolean("sales_closed")))
			.single();
	}

	/** Sets the departure's online seats and whether its online sales are closed */
	void save(String runId, LocalDate date, int capacity, boolean salesClosed) {
		jdbc.sql("""
				INSERT INTO run_quota (run_id, travel_date, capacity, sales_closed) VALUES (?, ?, ?, ?) AS new
				ON DUPLICATE KEY UPDATE capacity = new.capacity, sales_closed = new.sales_closed""")
			.params(runId, date, capacity, salesClosed)
			.update();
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
