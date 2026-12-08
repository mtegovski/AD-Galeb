package mk.galeb.booking.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import mk.galeb.booking.PaidEventsRecorder;
import mk.galeb.booking.TestcontainersConfiguration;
import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;
import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.SiteLocale;
import mk.galeb.booking.common.SkopjeTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

/**
 * Booking options and order creation against a real MySQL, including the race for the last seat.
 * Needs Docker. Not {@code @Transactional}: orders must really commit for the seat count to see them.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({ TestcontainersConfiguration.class, PaidEventsRecorder.class })
@Testcontainers(disabledWithoutDocker = true)
class OrderFlowTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	JsonMapper jsonMapper;

	@Autowired
	OrderService orderService;

	@Autowired
	Clock clock;

	LocalDate travelDate;

	@BeforeEach
	void cleanDatabase() {
		jdbc.sql("DELETE FROM payment_events").update();
		jdbc.sql("DELETE FROM order_passengers").update();
		jdbc.sql("DELETE FROM orders").update();
		jdbc.sql("DELETE FROM run_quota").update();
		travelDate = SkopjeTime.today(clock).plusDays(7);
	}

	Map<String, Object> order(String run, String to, List<Map<String, Object>> passengers) {
		return Map.of("run", run, "to", to, "date", travelDate.toString(), "locale", "mk", "email",
				"ana@example.com", "phone", "+389 70 123 456", "passengers", passengers, "acceptTerms", true);
	}

	static Map<String, Object> passenger(String name, String type, String fare) {
		return Map.of("name", name, "type", type, "fare", fare);
	}

	String json(Object body) {
		return jsonMapper.writeValueAsString(body);
	}

	@Test
	void showsPricesAndSeatsOfADeparture() throws Exception {
		mvc.perform(get("/booking/options").param("run", "R3-1745").param("to", "BEG")
			.param("date", travelDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.departureTime").value("17:45"))
			.andExpect(jsonPath("$.arrivalTime").value("04:30"))
			.andExpect(jsonPath("$.arrivalDayOffset").value(1))
			.andExpect(jsonPath("$.international").value(true))
			.andExpect(jsonPath("$.fares.adult.one_way").value(2700))
			.andExpect(jsonPath("$.fares.child.return").value(2350))
			.andExpect(jsonPath("$.fares.student").doesNotExist())
			.andExpect(jsonPath("$.seatsLeft").value(10))
			.andExpect(jsonPath("$.salesOpen").value(true));
	}

	@Test
	void optionsForSkopjeViaBitola() throws Exception {
		mvc.perform(get("/booking/options").param("run", "R5-1530").param("to", "SKP")
			.param("date", travelDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.to").value("SKPBIT"))
			.andExpect(jsonPath("$.fares.adult.one_way").value(1050))
			.andExpect(jsonPath("$.fares.adult.return").doesNotExist());
	}

	@Test
	void unknownDepartureIsNotBookable() throws Exception {
		mvc.perform(get("/booking/options").param("run", "R2-0800").param("to", "OHR")
			.param("date", travelDate.toString()))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.error").value("NOT_BOOKABLE"));
	}

	@Test
	void createsAnOrderThatHoldsSeatsAndReturnsTheBankForm() throws Exception {
		String body = json(order("R3-1745", "BEG", List.of(passenger("Ana Petrovska", "adult", "return"),
				passenger("Marko Petrovski", "child", "return"))));

		String response = mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isCreated())
			.andExpect(header().exists("Location"))
			.andExpect(jsonPath("$.amountMkd").value(4700 + 2350))
			.andExpect(jsonPath("$.gateway.method").value("POST"))
			.andExpect(jsonPath("$.gateway.action").value("http://localhost:8080/dev/fake-gateway"))
			.andReturn()
			.getResponse()
			.getContentAsString();
		String orderId = jsonMapper.readTree(response).get("orderId").asString();

		Map<String, Object> row = jdbc.sql("SELECT * FROM orders WHERE public_id = ?").param(orderId).query().singleRow();
		assertThat(row).containsEntry("status", "PENDING")
			.containsEntry("to_city", "BEG")
			.containsEntry("departure_time", "17:45")
			.containsEntry("gateway", "fake");
		assertThat(jdbc.sql("SELECT passenger_type, fare, price_mkd FROM order_passengers ORDER BY id")
			.query()
			.listOfRows()).extracting(r -> r.get("passenger_type") + "/" + r.get("fare") + "/" + r.get("price_mkd"))
			.containsExactly("adult/return/4700", "child/return/2350");
		assertThat(jdbc.sql("SELECT COUNT(*) FROM payment_events WHERE kind = 'request'").query(Integer.class).single())
			.isEqualTo(1);

		mvc.perform(get("/booking/options").param("run", "R3-1745").param("to", "BEG")
			.param("date", travelDate.toString())).andExpect(jsonPath("$.seatsLeft").value(8));
	}

	@Test
	void storesSkopjeViaBitolaAsTheRoutePricesIt() throws Exception {
		mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON)
			.content(json(order("R5-1530", "SKP", List.of(passenger("Ana", "student", "return"))))))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.amountMkd").value(1050));

		assertThat(jdbc.sql("SELECT to_city FROM orders").query(String.class).single()).isEqualTo("SKPBIT");
	}

	@Test
	void refusesInvalidFields() throws Exception {
		Map<String, Object> body = new java.util.HashMap<>(order("R1-0530", "SKP", List.of()));
		body.put("email", "not-an-email");

		mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(json(body)))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.error").value("INVALID_INPUT"))
			.andExpect(jsonPath("$.details.fields.email").exists())
			.andExpect(jsonPath("$.details.fields.passengers").exists());
	}

	@Test
	void refusesUnreadableJsonWithoutInternals() throws Exception {
		mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"tomorrow\"}"))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.error").value("INVALID_INPUT"))
			.andExpect(jsonPath("$.message").value("The request body is not valid JSON or has values of the wrong type"));
	}

	@Test
	void refusesAnOrderWithoutAcceptedTerms() throws Exception {
		Map<String, Object> body = new java.util.HashMap<>(
				order("R1-0530", "SKP", List.of(passenger("Ana", "adult", "one_way"))));
		body.put("acceptTerms", false);

		mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(json(body)))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.error").value("TERMS_NOT_ACCEPTED"));
	}

	@Test
	void refusesAOneWayStudentTicket() throws Exception {
		mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON)
			.content(json(order("R1-0530", "SKP", List.of(passenger("Ana", "student", "one_way"))))))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.error").value("TYPE_NOT_AVAILABLE"));

		assertThat(jdbc.sql("SELECT COUNT(*) FROM orders").query(Integer.class).single()).isZero();
	}

	@Test
	void refusesMoreSeatsThanAreLeft() throws Exception {
		jdbc.sql("INSERT INTO run_quota (run_id, travel_date, capacity) VALUES ('R1-0530', ?, 1)")
			.param(travelDate)
			.update();

		mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON)
			.content(json(order("R1-0530", "SKP",
					List.of(passenger("Ana", "adult", "one_way"), passenger("Ivan", "adult", "one_way"))))))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.error").value("SOLD_OUT"))
			.andExpect(jsonPath("$.details.seatsLeft").value(1));
	}

	@Test
	void refusesWhenTheOfficeClosedSales() throws Exception {
		jdbc.sql("INSERT INTO run_quota (run_id, travel_date, capacity, sales_closed) VALUES ('R1-0530', ?, 10, TRUE)")
			.param(travelDate)
			.update();

		mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON)
			.content(json(order("R1-0530", "SKP", List.of(passenger("Ana", "adult", "one_way"))))))
			.andExpect(status().isGone())
			.andExpect(jsonPath("$.error").value("SALES_CLOSED"));
	}

	@Test
	void expiredHoldsFreeTheirSeats() throws Exception {
		jdbc.sql("INSERT INTO run_quota (run_id, travel_date, capacity) VALUES ('R1-0530', ?, 1)")
			.param(travelDate)
			.update();
		LocalDateTime past = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).minusMinutes(1);
		long expired = jdbc.sql("""
				INSERT INTO orders (public_id, run_id, route_id, to_city, travel_date, departure_time, email, phone,
				                    locale, amount_mkd, status, gateway, gateway_order_id, held_until, created_at)
				VALUES ('expired-order-00000000', 'R1-0530', 'R1', 'SKP', ?, '05:30', 'x@example.com', '070000000',
				        'mk', 950, 'PENDING', 'fake', 'GLBEXPIRED', ?, ?)""")
			.params(travelDate, past, past.minusMinutes(15))
			.update();
		assertThat(expired).isEqualTo(1);
		jdbc.sql("""
				INSERT INTO order_passengers (order_id, passenger_name, passenger_type, fare, price_mkd)
				SELECT id, 'X', 'adult', 'one_way', 950 FROM orders WHERE public_id = 'expired-order-00000000'""")
			.update();

		mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON)
			.content(json(order("R1-0530", "SKP", List.of(passenger("Ana", "adult", "one_way"))))))
			.andExpect(status().isCreated());
	}

	/** Many buyers at once for the last seat: exactly one gets it, nobody gets an error other than SOLD_OUT */
	@Test
	void onlyOneBuyerGetsTheLastSeat() throws Exception {
		jdbc.sql("INSERT INTO run_quota (run_id, travel_date, capacity) VALUES ('R3-1745', ?, 1)")
			.param(travelDate)
			.update();

		List<String> outcomes = race(8);

		assertThat(outcomes).containsOnly("OK", "SOLD_OUT");
		assertThat(outcomes).filteredOn("OK"::equals).hasSize(1);
		assertThat(jdbc.sql("SELECT COUNT(*) FROM order_passengers").query(Integer.class).single()).isEqualTo(1);
	}

	/**
	 * The first sales of a departure race to create its quota row (the case the deadlock retry is
	 * for): the default quota of 10 is sold exactly, and no lock error reaches a buyer.
	 */
	@Test
	void firstBuyersOfADepartureFillTheDefaultQuotaExactly() throws Exception {
		List<String> outcomes = race(13);

		assertThat(outcomes).containsOnly("OK", "SOLD_OUT");
		assertThat(outcomes).filteredOn("OK"::equals).hasSize(10);
		assertThat(jdbc.sql("SELECT capacity FROM run_quota WHERE run_id = 'R3-1745' AND travel_date = ?")
			.param(travelDate)
			.query(Integer.class)
			.single()).isEqualTo(10);
	}

	/**
	 * {@code buyers} threads each ordering one seat on R3-1745 at the same moment; the outcome of
	 * each: "OK", the error code, or the class of any other exception
	 */
	List<String> race(int buyers) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		List<Future<String>> results = new ArrayList<>();
		List<String> outcomes = Collections.synchronizedList(new ArrayList<>());
		try (ExecutorService pool = Executors.newFixedThreadPool(buyers)) {
			for (int i = 0; i < buyers; i++) {
				String name = "Buyer " + i;
				results.add(pool.submit(() -> {
					start.await();
					try {
						orderService.create(new CreateOrderRequest("R3-1745", "BEG", travelDate, SiteLocale.MK,
								"buyer@example.com", "+38970123456",
								List.of(new CreateOrderRequest.Passenger(name, PassengerType.ADULT, FareType.ONE_WAY)),
								true, null), "127.0.0.1");
						return "OK";
					}
					catch (BookingException e) {
						return e.code();
					}
					catch (RuntimeException e) {
						return e.getClass().getSimpleName();
					}
				}));
			}
			start.countDown();
			for (Future<String> result : results) {
				outcomes.add(result.get());
			}
		}
		return outcomes;
	}

}
