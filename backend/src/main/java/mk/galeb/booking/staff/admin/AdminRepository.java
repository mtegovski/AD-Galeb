package mk.galeb.booking.staff.admin;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;
import mk.galeb.booking.order.OrderStatus;
import mk.galeb.booking.staff.StaffTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Read-only queries for the office's order pages. Times are UTC as stored. */
@Repository
class AdminRepository {

	/** Most orders one search shows or exports */
	static final int LIMIT = 500;

	private final JdbcClient jdbc;

	AdminRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * @param travelDate  orders for this travel date
	 * @param paidFromUtc paid at or after (for the bank statement); with {@code paidToUtc}
	 * @param text        order id, bank order id, ticket number, or part of an email, phone or
	 *                    passenger name
	 */
	public record Search(LocalDate travelDate, OrderStatus status, String run, LocalDateTime paidFromUtc,
			LocalDateTime paidToUtc, String text) {
	}

	public record OrderLine(long id, String publicId, String gatewayOrderId, String gatewayRef, OrderStatus status,
			String reviewReason, String runId, String toCity, LocalDate travelDate, String departureTime, int seats,
			int amountMkd, String email, String phone, LocalDateTime createdAt, LocalDateTime paidAt) {

		public LocalDateTime createdLocal() {
			return StaffTime.local(createdAt);
		}

		public LocalDateTime paidLocal() {
			return StaffTime.local(paidAt);
		}

	}

	private static final String ORDER_LINE = """
			SELECT o.id, o.public_id, o.gateway_order_id, o.gateway_ref, o.status, o.review_reason, o.run_id,
			       o.to_city, o.travel_date, o.departure_time, o.amount_mkd, o.email, o.phone, o.created_at, o.paid_at,
			       (SELECT COUNT(*) FROM order_passengers p WHERE p.order_id = o.id) AS seats
			  FROM orders o""";

	List<OrderLine> search(Search search) {
		StringBuilder sql = new StringBuilder(ORDER_LINE).append(" WHERE 1 = 1");
		Map<String, Object> params = new LinkedHashMap<>();
		if (search.travelDate() != null) {
			sql.append(" AND o.travel_date = :travelDate");
			params.put("travelDate", search.travelDate());
		}
		if (search.status() != null) {
			sql.append(" AND o.status = :status");
			params.put("status", search.status().name());
		}
		if (search.run() != null) {
			sql.append(" AND o.run_id = :run");
			params.put("run", search.run());
		}
		if (search.paidFromUtc() != null) {
			sql.append(" AND o.paid_at >= :paidFrom");
			params.put("paidFrom", search.paidFromUtc());
		}
		if (search.paidToUtc() != null) {
			sql.append(" AND o.paid_at < :paidTo");
			params.put("paidTo", search.paidToUtc());
		}
		if (search.text() != null) {
			sql.append(" ").append("""
					AND (o.public_id = :text OR o.gateway_order_id = :text OR o.email LIKE :like OR o.phone LIKE :like
					      OR EXISTS (SELECT 1 FROM order_passengers p WHERE p.order_id = o.id AND p.passenger_name LIKE :like)
					      OR EXISTS (SELECT 1 FROM tickets t WHERE t.order_id = o.id AND t.ticket_no = :ticketNo))""");
			params.put("text", search.text());
			// The text is matched as typed: LIKE's wildcards in it are escaped
			params.put("like", "%" + search.text().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
			params.put("ticketNo", search.text().toUpperCase(Locale.ROOT));
		}
		sql.append(" ORDER BY o.created_at DESC LIMIT ").append(LIMIT);
		return jdbc.sql(sql.toString()).params(params).query(AdminRepository::orderLine).list();
	}

	int countWithStatus(OrderStatus status) {
		return jdbc.sql("SELECT COUNT(*) FROM orders WHERE status = ?").param(status.name()).query(Integer.class).single();
	}

	Optional<OrderLine> order(String publicId) {
		return jdbc.sql(ORDER_LINE + " WHERE o.public_id = ?").param(publicId).query(AdminRepository::orderLine).optional();
	}

	private static OrderLine orderLine(ResultSet rs, int row) throws SQLException {
		return new OrderLine(rs.getLong("id"), rs.getString("public_id"), rs.getString("gateway_order_id"),
				rs.getString("gateway_ref"), OrderStatus.valueOf(rs.getString("status")), rs.getString("review_reason"),
				rs.getString("run_id"), rs.getString("to_city"), rs.getObject("travel_date", LocalDate.class),
				rs.getString("departure_time"), rs.getInt("seats"), rs.getInt("amount_mkd"), rs.getString("email"),
				rs.getString("phone"), rs.getObject("created_at", LocalDateTime.class),
				rs.getObject("paid_at", LocalDateTime.class));
	}

	/**
	 * A passenger with their ticket, if issued.
	 *
	 * @param outboundUsedAt UTC, null until scanned
	 * @param returnUsedAt   UTC, null until scanned (or without a return part)
	 */
	public record Passenger(String name, PassengerType type, FareType fare, int priceMkd, String ticketNo, String ticketStatus,
			LocalDateTime outboundUsedAt, LocalDate returnValidUntil, LocalDateTime returnUsedAt, String returnUsedRun) {

		public LocalDateTime outboundUsedLocal() {
			return StaffTime.local(outboundUsedAt);
		}

		public LocalDateTime returnUsedLocal() {
			return StaffTime.local(returnUsedAt);
		}

	}

	List<Passenger> passengers(long orderId) {
		return jdbc.sql("""
				SELECT p.passenger_name, p.passenger_type, p.fare, p.price_mkd, t.ticket_no, t.status,
				       ob.used_at AS outbound_used_at, rt.valid_until AS return_valid_until,
				       rt.used_at AS return_used_at, rt.used_run_id AS return_used_run
				  FROM order_passengers p
				  LEFT JOIN tickets t ON t.order_passenger_id = p.id
				  LEFT JOIN ticket_coupons ob ON ob.ticket_id = t.id AND ob.leg = 'outbound'
				  LEFT JOIN ticket_coupons rt ON rt.ticket_id = t.id AND rt.leg = 'return'
				 WHERE p.order_id = ? ORDER BY p.id""")
			.param(orderId)
			.query((rs, row) -> new Passenger(rs.getString("passenger_name"),
					PassengerType.fromCode(rs.getString("passenger_type")), FareType.fromCode(rs.getString("fare")),
					rs.getInt("price_mkd"), rs.getString("ticket_no"), rs.getString("status"),
					rs.getObject("outbound_used_at", LocalDateTime.class),
					rs.getObject("return_valid_until", LocalDate.class),
					rs.getObject("return_used_at", LocalDateTime.class), rs.getString("return_used_run")))
			.list();
	}

	public record Email(String kind, String status, int attempts, String lastError, LocalDateTime createdAt,
			LocalDateTime updatedAt) {

		public LocalDateTime updatedLocal() {
			return StaffTime.local(updatedAt);
		}

	}

	List<Email> emails(long orderId) {
		return jdbc.sql("""
				SELECT kind, status, attempts, last_error, created_at, updated_at FROM email_log
				 WHERE order_id = ? ORDER BY id""")
			.param(orderId)
			.query((rs, row) -> new Email(rs.getString("kind"), rs.getString("status"), rs.getInt("attempts"),
					rs.getString("last_error"), rs.getObject("created_at", LocalDateTime.class),
					rs.getObject("updated_at", LocalDateTime.class)))
			.list();
	}

	/** @param hashValid whether the bank's signature checked out; null for our own entries */
	public record PaymentEvent(String kind, Boolean hashValid, LocalDateTime createdAt, String payload) {

		public LocalDateTime createdLocal() {
			return StaffTime.local(createdAt);
		}

	}

	List<PaymentEvent> paymentEvents(long orderId) {
		return jdbc.sql("SELECT kind, hash_valid, created_at, payload FROM payment_events WHERE order_id = ? ORDER BY id")
			.param(orderId)
			.query((rs, row) -> new PaymentEvent(rs.getString("kind"), rs.getObject("hash_valid", Boolean.class),
					rs.getObject("created_at", LocalDateTime.class), rs.getString("payload")))
			.list();
	}

}
