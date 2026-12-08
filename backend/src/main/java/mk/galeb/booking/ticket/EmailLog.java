package mk.galeb.booking.ticket;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/**
 * The ticket emails to send, one row per email (the first, and each resend). A sender claims a
 * row by moving its {@code next_attempt_at} forward, so the background sender and the retry job
 * never send the same row at once. Times come from the app's clock, in UTC.
 */
@Repository
public class EmailLog {

	public enum Kind {
		TICKETS, RESEND
	}

	public enum Status {
		QUEUED, SENT, FAILED
	}

	/** A row claimed for one attempt; {@code attempts} counts this one */
	record Claimed(long id, long orderId, int attempts) {
	}

	private final JdbcClient jdbc;

	EmailLog(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	long queue(long orderId, Kind kind, LocalDateTime now) {
		// DATETIME rounds fractions to the nearest second, which could put the row's first attempt
		// in the future; whole seconds keep it due at once
		LocalDateTime at = now.truncatedTo(ChronoUnit.SECONDS);
		KeyHolder key = new GeneratedKeyHolder();
		jdbc.sql("""
				INSERT INTO email_log (order_id, kind, status, attempts, next_attempt_at, created_at, updated_at)
				VALUES (?, ?, 'QUEUED', 0, ?, ?, ?)""")
			.params(orderId, kind.name().toLowerCase(Locale.ROOT), at, at, at)
			.update(key, "id");
		return key.getKey().longValue();
	}

	/**
	 * Claims a queued row that is due, for one attempt until {@code leaseUntil}.
	 *
	 * @return the row, or empty if it isn't due, is sent or failed, or someone else claimed it
	 */
	Optional<Claimed> claim(long id, LocalDateTime now, LocalDateTime leaseUntil) {
		int claimed = jdbc.sql("""
				UPDATE email_log SET attempts = attempts + 1, next_attempt_at = ?, updated_at = ?
				 WHERE id = ? AND status = 'QUEUED' AND next_attempt_at <= ?""")
			.params(leaseUntil, now, id, now)
			.update();
		if (claimed == 0) {
			return Optional.empty();
		}
		return jdbc.sql("SELECT id, order_id, attempts FROM email_log WHERE id = ?")
			.param(id)
			.query((rs, row) -> new Claimed(rs.getLong("id"), rs.getLong("order_id"), rs.getInt("attempts")))
			.optional();
	}

	void sent(long id, LocalDateTime now) {
		jdbc.sql("UPDATE email_log SET status = 'SENT', last_error = NULL, next_attempt_at = NULL, updated_at = ? WHERE id = ?")
			.params(now, id)
			.update();
	}

	void retryAt(long id, LocalDateTime nextAttemptAt, String error, LocalDateTime now) {
		jdbc.sql("UPDATE email_log SET next_attempt_at = ?, last_error = ?, updated_at = ? WHERE id = ?")
			.params(nextAttemptAt, error, now, id)
			.update();
	}

	void failed(long id, String error, LocalDateTime now) {
		jdbc.sql("""
				UPDATE email_log SET status = 'FAILED', next_attempt_at = NULL, last_error = ?, updated_at = ?
				 WHERE id = ?""")
			.params(error, now, id)
			.update();
	}

	/** Queued rows due for an attempt, oldest first */
	List<Long> due(LocalDateTime now, int limit) {
		return jdbc.sql("""
				SELECT id FROM email_log WHERE status = 'QUEUED' AND next_attempt_at <= ?
				 ORDER BY next_attempt_at LIMIT ?""")
			.params(now, limit)
			.query(Long.class)
			.list();
	}

	/** Resends of the order asked for since {@code since}; call with the order row locked */
	int resendsSince(long orderId, LocalDateTime since) {
		return jdbc.sql("SELECT COUNT(*) FROM email_log WHERE order_id = ? AND kind = 'resend' AND created_at > ?")
			.params(orderId, since)
			.query(Integer.class)
			.single();
	}

	/** Status of the order's latest email, if it has one */
	public Optional<Status> latestStatus(long orderId) {
		return jdbc.sql("SELECT status FROM email_log WHERE order_id = ? ORDER BY id DESC LIMIT 1")
			.param(orderId)
			.query((rs, row) -> Status.valueOf(rs.getString("status")))
			.optional();
	}

}
