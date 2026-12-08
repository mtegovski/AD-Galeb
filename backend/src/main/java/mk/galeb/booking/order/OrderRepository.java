package mk.galeb.booking.order;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;
import mk.galeb.booking.common.SiteLocale;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** The {@code orders}, {@code order_passengers} and {@code payment_events} tables. */
@Repository
class OrderRepository {

	private final JdbcClient jdbc;

	private final JsonMapper jsonMapper;

	OrderRepository(JdbcClient jdbc, JsonMapper jsonMapper) {
		this.jdbc = jdbc;
		this.jsonMapper = jsonMapper;
	}

	/** A new order, waiting for payment. Times are UTC. */
	record NewOrder(String publicId, String runId, String routeId, String toCity, LocalDate travelDate,
			LocalTime departureTime, String email, String phone, SiteLocale locale, int amountMkd, String gateway,
			String gatewayOrderId, LocalDateTime heldUntil, LocalDateTime createdAt) {
	}

	record NewPassenger(String name, PassengerType type, FareType fare, int priceMkd) {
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

	/** Records a message to or from the bank; never contains card data */
	void insertPaymentEvent(Long orderId, String kind, Boolean hashValid, Map<String, ?> payload,
			LocalDateTime createdAt) {
		jdbc.sql("""
				INSERT INTO payment_events (order_id, kind, hash_valid, payload, created_at)
				VALUES (?, ?, ?, ?, ?)""")
			.params(orderId, kind, hashValid, jsonMapper.writeValueAsString(payload), createdAt)
			.update();
	}

}
