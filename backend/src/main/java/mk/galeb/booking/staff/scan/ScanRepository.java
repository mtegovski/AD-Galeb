package mk.galeb.booking.staff.scan;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Tickets as the scanner sees them, with their coupons; and marking a coupon used. */
@Repository
class ScanRepository {

	private static final String TICKET = """
			SELECT t.id, t.ticket_no, t.passenger_name, t.passenger_type, t.fare, t.status, o.to_city
			  FROM tickets t JOIN orders o ON o.id = t.order_id""";

	private final JdbcClient jdbc;

	ScanRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** @param toCity the destination the ticket was bought to, e.g. "SKP" */
	record Ticket(long id, String ticketNo, String name, PassengerType type, FareType fare, boolean voided,
			String toCity) {
	}

	/**
	 * @param runId      the outbound coupon's run (null for a return)
	 * @param travelDate the outbound coupon's date (null for a return)
	 * @param usedAt     UTC; null while unused
	 * @param usedScanId the phone's id for the scan that used it; null for scans that had none
	 */
	record Coupon(long id, String leg, String runId, LocalDate travelDate, LocalDate validFrom, LocalDate validUntil,
			LocalDateTime usedAt, String usedRunId, LocalDate usedTravelDate, String usedScanId) {

		boolean used() {
			return usedAt != null;
		}

	}

	/** A ticket booked on a run from Ohrid, for the phone's offline list */
	record ListedTicket(String token, boolean voided, boolean used) {
	}

	/** Tickets whose outbound part is this run and date */
	List<ListedTicket> outboundOf(String runId, LocalDate date) {
		return jdbc.sql("""
				SELECT t.qr_token, t.status, c.used_at FROM ticket_coupons c JOIN tickets t ON t.id = c.ticket_id
				 WHERE c.leg = 'outbound' AND c.run_id = ? AND c.travel_date = ?""")
			.params(runId, date)
			.query((rs, row) -> new ListedTicket(rs.getString("qr_token"), "VOID".equals(rs.getString("status")),
					rs.getObject("used_at") != null))
			.list();
	}

	Optional<Ticket> byToken(String token) {
		return jdbc.sql(TICKET + " WHERE t.qr_token = ?").param(token).query(ScanRepository::ticket).optional();
	}

	Optional<Ticket> byTicketNo(String ticketNo) {
		return jdbc.sql(TICKET + " WHERE t.ticket_no = ?").param(ticketNo).query(ScanRepository::ticket).optional();
	}

	Optional<Coupon> coupon(long ticketId, String leg) {
		return jdbc.sql("""
				SELECT id, leg, run_id, travel_date, valid_from, valid_until, used_at, used_run_id, used_travel_date,
				       used_scan_id
				  FROM ticket_coupons WHERE ticket_id = ? AND leg = ?""")
			.params(ticketId, leg)
			.query(ScanRepository::coupon)
			.optional();
	}

	/**
	 * Marks the coupon used, only if nobody has: of two phones scanning the same ticket at once,
	 * exactly one succeeds.
	 *
	 * @return whether this call marked it
	 */
	boolean markUsed(long couponId, LocalDateTime usedAtUtc, String runId, LocalDate travelDate, int staffId,
			String scanId, boolean offline) {
		return jdbc.sql("""
				UPDATE ticket_coupons
				   SET used_at = ?, used_run_id = ?, used_travel_date = ?, used_by_staff_id = ?,
				       used_scan_id = ?, used_offline = ?
				 WHERE id = ? AND used_at IS NULL
				   AND EXISTS (SELECT 1 FROM tickets t WHERE t.id = ticket_coupons.ticket_id AND t.status = 'VALID')""")
			.params(usedAtUtc, runId, travelDate, staffId, scanId, offline, couponId)
			.update() == 1;
	}

	/** Records a scan made offline and sent later; the first record of a scan id stays */
	void recordOffline(String scanId, int staffId, String runId, LocalDate travelDate, LocalDateTime scannedAtUtc,
			LocalDateTime receivedAtUtc, String result, String ticketNo) {
		jdbc.sql("""
				INSERT IGNORE INTO offline_scans
				  (scan_id, staff_user_id, run_id, travel_date, scanned_at, received_at, result, ticket_no)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")
			.params(scanId, staffId, runId, travelDate, scannedAtUtc, receivedAtUtc, result, ticketNo)
			.update();
	}


	private static Ticket ticket(ResultSet rs, int row) throws SQLException {
		return new Ticket(rs.getLong("id"), rs.getString("ticket_no"), rs.getString("passenger_name"),
				PassengerType.fromCode(rs.getString("passenger_type")), FareType.fromCode(rs.getString("fare")),
				"VOID".equals(rs.getString("status")), rs.getString("to_city"));
	}

	private static Coupon coupon(ResultSet rs, int row) throws SQLException {
		return new Coupon(rs.getLong("id"), rs.getString("leg"), rs.getString("run_id"),
				rs.getObject("travel_date", LocalDate.class), rs.getObject("valid_from", LocalDate.class),
				rs.getObject("valid_until", LocalDate.class), rs.getObject("used_at", LocalDateTime.class),
				rs.getString("used_run_id"), rs.getObject("used_travel_date", LocalDate.class),
				rs.getString("used_scan_id"));
	}

}
