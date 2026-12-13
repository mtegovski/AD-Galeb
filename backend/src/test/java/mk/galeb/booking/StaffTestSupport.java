package mk.galeb.booking;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;
import mk.galeb.booking.common.SiteLocale;
import mk.galeb.booking.order.CreateOrderRequest;
import mk.galeb.booking.order.CreatedOrder;
import mk.galeb.booking.order.OrderService;
import mk.galeb.booking.payment.FakeGateway;
import mk.galeb.booking.staff.StaffAccounts;
import mk.galeb.booking.staff.StaffRole;
import mk.galeb.booking.staff.StaffUser;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Issued tickets and staff accounts for the staff tools' tests. Orders are bought a week ahead (the
 * booking rules allow nothing else), then moved to the date a test needs.
 */
public final class StaffTestSupport {

	public static final String PASSWORD = "correct horse battery";

	private static final AtomicInteger customers = new AtomicInteger();

	private final OrderService orders;

	private final FakeGateway gateway;

	private final MockMvc mvc;

	private final JdbcClient jdbc;

	private final StaffAccounts accounts;

	public StaffTestSupport(OrderService orders, FakeGateway gateway, MockMvc mvc, JdbcClient jdbc,
			StaffAccounts accounts) {
		this.orders = orders;
		this.gateway = gateway;
		this.mvc = mvc;
		this.jdbc = jdbc;
		this.accounts = accounts;
	}

	/** A staff account in the database, and its signed-in form */
	public StaffUser staff(String username, StaffRole role) {
		accounts.save(username, PASSWORD, role);
		return (StaffUser) accounts.loadUserByUsername(username);
	}

	/** An order bought, paid and issued for {@code bookedFor}, then moved to {@code travelDate} */
	public CreatedOrder issued(String run, String to, LocalDate bookedFor, LocalDate travelDate,
			CreateOrderRequest.Passenger... passengers) throws Exception {
		CreatedOrder order = orders.create(new CreateOrderRequest(run, to, bookedFor, SiteLocale.MK,
				"staff-test" + customers.incrementAndGet() + "@example.com", "+38970123456", List.of(passengers), true,
				null), "127.0.0.1");
		MockHttpServletRequestBuilder request = post("/payments/return").contentType(MediaType.APPLICATION_FORM_URLENCODED);
		gateway.signedResult(order.gateway().fields().get("orderId"), Long.toString(order.amountMkd() * 100L), "807", true)
			.forEach(request::param);
		mvc.perform(request).andExpect(status().isSeeOther());
		moveTo(order, travelDate, travelDate.plusDays(30));
		return order;
	}

	/** Moves the order and its tickets to another travel date, with the return valid until {@code returnUntil} */
	public void moveTo(CreatedOrder order, LocalDate travelDate, LocalDate returnUntil) {
		long id = orderId(order);
		jdbc.sql("UPDATE orders SET travel_date = ? WHERE id = ?").params(travelDate, id).update();
		jdbc.sql("""
				UPDATE ticket_coupons c JOIN tickets t ON t.id = c.ticket_id
				   SET c.travel_date = IF(c.leg = 'outbound', ?, NULL), c.valid_from = ?,
				       c.valid_until = IF(c.leg = 'outbound', ?, ?)
				 WHERE t.order_id = ?""")
			.params(travelDate, travelDate, travelDate, returnUntil, id)
			.update();
	}

	public long orderId(CreatedOrder order) {
		return jdbc.sql("SELECT id FROM orders WHERE public_id = ?").param(order.orderId()).query(Long.class).single();
	}

	public List<String> tokens(CreatedOrder order) {
		return jdbc.sql("SELECT qr_token FROM tickets WHERE order_id = ? ORDER BY id")
			.param(orderId(order))
			.query(String.class)
			.list();
	}

	public List<String> ticketNumbers(CreatedOrder order) {
		return jdbc.sql("SELECT ticket_no FROM tickets WHERE order_id = ? ORDER BY id")
			.param(orderId(order))
			.query(String.class)
			.list();
	}

	public static CreateOrderRequest.Passenger adult(String name, FareType fare) {
		return new CreateOrderRequest.Passenger(name, PassengerType.ADULT, fare);
	}

	public static CreateOrderRequest.Passenger student(String name) {
		return new CreateOrderRequest.Passenger(name, PassengerType.STUDENT, FareType.RETURN);
	}

}
