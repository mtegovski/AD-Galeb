package mk.galeb.booking.staff.scan;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Passengers of one run on one date. */
@Repository
class ManifestRepository {

	private static final String COLUMNS = """
			SELECT t.ticket_no, t.passenger_name, t.passenger_type, t.fare, t.status, o.to_city, c.used_at
			  FROM ticket_coupons c
			  JOIN tickets t ON t.id = c.ticket_id
			  JOIN orders o ON o.id = t.order_id""";

	private final JdbcClient jdbc;

	ManifestRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** @param usedAt UTC, null until scanned */
	record Row(String ticketNo, String name, PassengerType type, FareType fare, boolean voided, String toCity,
			LocalDateTime usedAt) {
	}

	/** Tickets whose outbound part is this run and date: known ahead, scanned or not */
	List<Row> outbound(String runId, LocalDate date) {
		return jdbc.sql(COLUMNS + " WHERE c.leg = 'outbound' AND c.run_id = ? AND c.travel_date = ? ORDER BY t.passenger_name")
			.params(runId, date)
			.query(ManifestRepository::row)
			.list();
	}

	/** Return parts used on this run and date (they're open, so only known once scanned) */
	List<Row> returnsUsed(String runId, LocalDate date) {
		return jdbc.sql(COLUMNS + " " + """
				 WHERE c.leg = 'return' AND c.used_run_id = ? AND c.used_travel_date = ? ORDER BY c.used_at""")
			.params(runId, date)
			.query(ManifestRepository::row)
			.list();
	}

	/** Passengers of paid orders on the departure that have no tickets yet (in review, or just paid) */
	int paidWithoutTickets(String runId, LocalDate date) {
		return jdbc.sql("""
				SELECT COUNT(*) FROM order_passengers p JOIN orders o ON o.id = p.order_id
				 WHERE o.run_id = ? AND o.travel_date = ?
				   AND (o.status = 'PAID' OR (o.status = 'NEEDS_REVIEW' AND o.paid_at IS NOT NULL))""")
			.params(runId, date)
			.query(Integer.class)
			.single();
	}

	private static Row row(ResultSet rs, int row) throws SQLException {
		return new Row(rs.getString("ticket_no"), rs.getString("passenger_name"),
				PassengerType.fromCode(rs.getString("passenger_type")), FareType.fromCode(rs.getString("fare")),
				"VOID".equals(rs.getString("status")), rs.getString("to_city"),
				rs.getObject("used_at", LocalDateTime.class));
	}

}
