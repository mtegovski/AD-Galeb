package mk.galeb.booking.order;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;
import mk.galeb.booking.common.SiteLocale;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** The {@code orders}, {@code order_passengers} and {@code payment_events} tables. Times are UTC. */
@Repository
public class OrderRepository {

	private static final String ORDER_COLUMNS = """
			id, public_id, run_id, route_id, to_city, travel_date, departure_time, email, phone, locale,
			amount_mkd, status, review_reason, gateway_order_id, gateway_ref, held_until, created_at, paid_at,
			(SELECT COUNT(*) FROM order_passengers p WHERE p.order_id = orders.id) AS seats""";

	private final JdbcClient jdbc;

	private final JsonMapper jsonMapper;

	OrderRepository(JdbcClient jdbc, JsonMapper jsonMapper) {
		this.jdbc = jdbc;
		this.jsonMapper = jsonMapper;
	}

	/** A new order, waiting for payment */
	record NewOrder(String publicId, String runId, String routeId, String toCity, LocalDate travelDate,
			LocalTime departureTime, String email, String phone, SiteLocale locale, int amountMkd, String gateway,
			String gatewayOrderId, LocalDateTime heldUntil, LocalDateTime createdAt) {
	}

	record NewPassenger(String name, PassengerType type, FareType fare, int priceMkd) {
	}

	/** An order as stored; {@code seats} is its number of passengers */
	public record OrderRow(long id, String publicId, String runId, String routeId, String toCity, LocalDate travelDate,
			String departureTime, String email, String phone, SiteLocale locale, int amountMkd, OrderStatus status,
			String reviewReason, String gatewayOrderId, String gatewayRef, LocalDateTime heldUntil,
			LocalDateTime createdAt, LocalDateTime paidAt, int seats) {
	}

	record PassengerRow(String name, PassengerType type, FareType fare, int priceMkd) {
	}

	/** Inserts the order as PENDING and returns its id */
	long insert(NewOrder order) {
		KeyHolder key = new GeneratedKeyHolder();
		jdbc.sql("""
				INSERT INTO orders (public_id, run_id, route_id, to_city, travel_date, departure_time, email, phone,
				                    locale, amount_mkd, status, gateway, gateway_order_id, held_until, created_at)
				VALUES (:publicId, :runId, :routeId, :toCity, :travelDate, :departureTime, :email, :phone,
				        :locale, :amountMkd, 'PENDING', :gateway, :gatewayOrderId, :heldUntil, :createdAt)""")
			.param("publicId", order.publicId())
			.param("runId", order.runId())
			.param("routeId", order.routeId())
			.param("toCity", order.toCity())
			.param("travelDate", order.travelDate())
			.param("departureTime", order.departureTime().toString().substring(0, 5))
			.param("email", order.email())
			.param("phone", order.phone())
			.param("locale", order.locale().code())
			.param("amountMkd", order.amountMkd())
			.param("gateway", order.gateway())
			.param("gatewayOrderId", order.gatewayOrderId())
			.param("heldUntil", order.heldUntil())
			.param("createdAt", order.createdAt())
			.update(key, "id");
		return key.getKey().longValue();
	}

	void insertPassengers(long orderId, List<NewPassenger> passengers) {
		for (NewPassenger passenger : passengers) {
			jdbc.sql("""
					INSERT INTO order_passengers (order_id, passenger_name, passenger_type, fare, price_mkd)
					VALUES (?, ?, ?, ?, ?)""")
				.params(orderId, passenger.name(), passenger.type().code(), passenger.fare().code(), passenger.priceMkd())
				.update();
		}
	}

	public Optional<OrderRow> findByPublicId(String publicId) {
		return jdbc.sql("SELECT " + ORDER_COLUMNS + " FROM orders WHERE public_id = ?")
			.param(publicId)
			.query(OrderRepository::orderRow)
			.optional();
	}

	public Optional<OrderRow> findById(long id) {
		return jdbc.sql("SELECT " + ORDER_COLUMNS + " FROM orders WHERE id = ?")
			.param(id)
			.query(OrderRepository::orderRow)
			.optional();
	}

	/** PAID orders paid before {@code paidBefore}: their tickets should have been issued already */
	public List<Long> paidBefore(LocalDateTime paidBefore, int limit) {
		return jdbc.sql("SELECT id FROM orders WHERE status = 'PAID' AND paid_at < ? ORDER BY paid_at LIMIT ?")
			.params(paidBefore, limit)
			.query(Long.class)
			.list();
	}

	Optional<OrderRow> findByGatewayOrderId(String gatewayOrderId) {
		return jdbc.sql("SELECT " + ORDER_COLUMNS + " FROM orders WHERE gateway_order_id = ?")
			.param(gatewayOrderId)
			.query(OrderRepository::orderRow)
			.optional();
	}

	/** PENDING orders created before {@code createdBefore}, oldest first */
	List<OrderRow> pendingCreatedBefore(LocalDateTime createdBefore, int limit) {
		return jdbc.sql("SELECT " + ORDER_COLUMNS
				+ " FROM orders WHERE status = 'PENDING' AND created_at < ? ORDER BY created_at LIMIT ?")
			.params(createdBefore, limit)
			.query(OrderRepository::orderRow)
			.list();
	}

	List<PassengerRow> passengers(long orderId) {
		return jdbc.sql("""
				SELECT passenger_name, passenger_type, fare, price_mkd FROM order_passengers
				 WHERE order_id = ? ORDER BY id""")
			.param(orderId)
			.query((rs, row) -> new PassengerRow(rs.getString("passenger_name"),
					PassengerType.fromCode(rs.getString("passenger_type")), FareType.fromCode(rs.getString("fare")),
					rs.getInt("price_mkd")))
			.list();
	}

	/** @param paid whether a payment was recorded (paid_at set) */
	public record LockedOrder(OrderStatus status, boolean paid) {
	}

	/** The order's status, locked until the transaction ends. Take the departure's seat lock first. */
	public LockedOrder lock(long orderId) {
		return jdbc.sql("SELECT status, paid_at FROM orders WHERE id = ? FOR UPDATE")
			.param(orderId)
			.query((rs, row) -> new LockedOrder(OrderStatus.valueOf(rs.getString("status")),
					rs.getObject("paid_at") != null))
			.single();
	}

	/**
	 * Moves the order from {@code from} to {@code to}, only if it is still in {@code from}.
	 * {@code gatewayRef} and {@code paidAt} are kept when null.
	 *
	 * @return whether the order changed (false: someone else moved it first)
	 */
	/**
	 * An issued order the passenger cancelled: REFUND_DUE, with the amount the office refunds.
	 *
	 * @return false when the order isn't ISSUED
	 */
	boolean markRefundDue(long orderId, int refundMkd) {
		return jdbc.sql("UPDATE orders SET status = 'REFUND_DUE', refund_due_mkd = ? WHERE id = ? AND status = 'ISSUED'")
			.params(refundMkd, orderId)
			.update() == 1;
	}

	/** The amount to refund for an order the passenger cancelled, if they did */
	public OptionalInt refundDue(long orderId) {
		Integer amount = jdbc.sql("SELECT refund_due_mkd FROM orders WHERE id = ?")
			.param(orderId)
			.query((rs, row) -> (Integer) rs.getObject("refund_due_mkd", Integer.class))
			.single();
		return amount == null ? OptionalInt.empty() : OptionalInt.of(amount);
	}

	public boolean changeStatus(long orderId, OrderStatus from, OrderStatus to, String reviewReason, String gatewayRef,
			LocalDateTime paidAt) {
		return jdbc.sql("""
				UPDATE orders
				   SET status = :to, review_reason = :reason,
				       gateway_ref = COALESCE(:gatewayRef, gateway_ref), paid_at = COALESCE(:paidAt, paid_at)
				 WHERE id = :id AND status = :from""")
			.param("to", to.name())
			.param("reason", reviewReason)
			.param("gatewayRef", gatewayRef)
			.param("paidAt", paidAt)
			.param("id", orderId)
			.param("from", from.name())
			.update() == 1;
	}

	/** A corrected address for the order's emails (the office fixes a typo before resending) */
	public void changeEmail(long orderId, String email) {
		jdbc.sql("UPDATE orders SET email = ? WHERE id = ?").params(email, orderId).update();
	}

	/** Records a message to or from the bank; never contains card data */
	void insertPaymentEvent(Long orderId, String kind, Boolean hashValid, Map<String, ?> payload,
			LocalDateTime createdAt) {
		jdbc.sql("""
				INSERT INTO payment_events (order_id, kind, hash_valid, payload, created_at)
				VALUES (?, ?, ?, ?, ?)""")
			.params(orderId, kind, hashValid, jsonMapper.writeValueAsString(payload), createdAt)
			.update();
	}

	private static OrderRow orderRow(ResultSet rs, int row) throws SQLException {
		return new OrderRow(rs.getLong("id"), rs.getString("public_id"), rs.getString("run_id"),
				rs.getString("route_id"), rs.getString("to_city"), rs.getObject("travel_date", LocalDate.class),
				rs.getString("departure_time"), rs.getString("email"), rs.getString("phone"),
				SiteLocale.fromCode(rs.getString("locale")), rs.getInt("amount_mkd"),
				OrderStatus.valueOf(rs.getString("status")), rs.getString("review_reason"),
				rs.getString("gateway_order_id"), rs.getString("gateway_ref"),
				rs.getObject("held_until", LocalDateTime.class), rs.getObject("created_at", LocalDateTime.class),
				rs.getObject("paid_at", LocalDateTime.class), rs.getInt("seats"));
	}

}
