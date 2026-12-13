package mk.galeb.booking.ticket;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/** Tickets and their coupons (outbound, and the open return of a return ticket). */
@Repository
public class TicketRepository {

	private static final String TICKET_COLUMNS = """
			t.id, t.order_id, t.ticket_no, t.passenger_name, t.passenger_type, t.fare, t.price_mkd, t.qr_token,
			t.status, r.valid_until AS return_valid_until""";

	private static final String FROM_TICKETS = """
			 FROM tickets t
			 LEFT JOIN ticket_coupons r ON r.ticket_id = t.id AND r.leg = 'return'""";

	private final JdbcClient jdbc;

	TicketRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** A passenger of a paid order, to make a ticket for */
	record Passenger(long id, String name, PassengerType type, FareType fare, int priceMkd) {
	}

	/**
	 * @param returnValidUntil last day the return coupon can be used; null for one-way tickets
	 */
	public record TicketRow(long id, long orderId, String ticketNo, String name, PassengerType type, FareType fare,
			int priceMkd, String token, TicketStatus status, LocalDate returnValidUntil) {
	}

	public enum TicketStatus {
		VALID, VOID
	}

	List<Passenger> passengersOf(long orderId) {
		return jdbc.sql("""
				SELECT id, passenger_name, passenger_type, fare, price_mkd FROM order_passengers
				 WHERE order_id = ? ORDER BY id""")
			.param(orderId)
			.query((rs, row) -> new Passenger(rs.getLong("id"), rs.getString("passenger_name"),
					PassengerType.fromCode(rs.getString("passenger_type")), FareType.fromCode(rs.getString("fare")),
					rs.getInt("price_mkd")))
			.list();
	}

	/**
	 * @throws org.springframework.dao.DuplicateKeyException if the ticket number or token is
	 *                                                       taken, or the passenger has a ticket
	 */
	long insertTicket(long orderId, Passenger passenger, String ticketNo, String token, LocalDateTime createdAt) {
		KeyHolder key = new GeneratedKeyHolder();
		jdbc.sql("""
				INSERT INTO tickets (order_id, order_passenger_id, ticket_no, passenger_name, passenger_type, fare,
				                     price_mkd, qr_token, status, created_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'VALID', ?)""")
			.params(orderId, passenger.id(), ticketNo, passenger.name(), passenger.type().code(),
					passenger.fare().code(), passenger.priceMkd(), token, createdAt)
			.update(key, "id");
		return key.getKey().longValue();
	}

	/** @param runId the outbound coupon's run (and {@code travelDate} its date); null for a return */
	void insertCoupon(long ticketId, String leg, String runId, LocalDate travelDate, LocalDate validFrom,
			LocalDate validUntil) {
		jdbc.sql("""
				INSERT INTO ticket_coupons (ticket_id, leg, run_id, travel_date, valid_from, valid_until)
				VALUES (?, ?, ?, ?, ?, ?)""")
			.params(ticketId, leg, runId, travelDate, validFrom, validUntil)
			.update();
	}

	public List<TicketRow> ofOrder(long orderId) {
		return jdbc.sql("SELECT " + TICKET_COLUMNS + " " + FROM_TICKETS + " WHERE t.order_id = ? ORDER BY t.id")
			.param(orderId)
			.query(TicketRepository::ticketRow)
			.list();
	}

	public Optional<TicketRow> byToken(String token) {
		return jdbc.sql("SELECT " + TICKET_COLUMNS + " " + FROM_TICKETS + " WHERE t.qr_token = ?")
			.param(token)
			.query(TicketRepository::ticketRow)
			.optional();
	}

	/** Voids every valid ticket of the order (refund); returns how many */
	/**
	 * Locks the order's coupons, the rows a scan locks first, and says whether any part of a ticket
	 * was used. A scan waiting on them then finds the tickets void (ScanRepository.markUsed).
	 */
	public boolean lockCouponsAnyUsed(long orderId) {
		return jdbc.sql("""
				SELECT c.used_at FROM ticket_coupons c JOIN tickets t ON t.id = c.ticket_id
				 WHERE t.order_id = ? FOR UPDATE OF c""")
			.param(orderId)
			.query((rs, row) -> rs.getObject("used_at") != null)
			.list()
			.contains(true);
	}

	/** Whether any part of the order's tickets was used, without locking */
	public boolean anyCouponUsed(long orderId) {
		return jdbc.sql("""
				SELECT COUNT(*) FROM ticket_coupons c JOIN tickets t ON t.id = c.ticket_id
				 WHERE t.order_id = ? AND c.used_at IS NOT NULL""")
			.param(orderId)
			.query(Integer.class)
			.single() > 0;
	}

	public int voidAllOf(long orderId) {
		return jdbc.sql("UPDATE tickets SET status = 'VOID' WHERE order_id = ? AND status = 'VALID'").param(orderId).update();
	}

	/** @return whether the ticket was valid and is now void */
	boolean voidByNumber(String ticketNo) {
		return jdbc.sql("UPDATE tickets SET status = 'VOID' WHERE ticket_no = ? AND status = 'VALID'")
			.param(ticketNo)
			.update() == 1;
	}

	Optional<TicketRow> byNumber(String ticketNo) {
		return jdbc.sql("SELECT " + TICKET_COLUMNS + " " + FROM_TICKETS + " WHERE t.ticket_no = ?")
			.param(ticketNo)
			.query(TicketRepository::ticketRow)
			.optional();
	}

	private static TicketRow ticketRow(ResultSet rs, int row) throws SQLException {
		return new TicketRow(rs.getLong("id"), rs.getLong("order_id"), rs.getString("ticket_no"),
				rs.getString("passenger_name"), PassengerType.fromCode(rs.getString("passenger_type")),
				FareType.fromCode(rs.getString("fare")), rs.getInt("price_mkd"), rs.getString("qr_token"),
				TicketStatus.valueOf(rs.getString("status")), rs.getObject("return_valid_until", LocalDate.class));
	}

}
