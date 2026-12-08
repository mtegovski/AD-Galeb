package mk.galeb.booking.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import mk.galeb.booking.CapturedMail;
import mk.galeb.booking.PaidEventsRecorder;
import mk.galeb.booking.TestDatabase;
import mk.galeb.booking.TestcontainersConfiguration;
import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;
import mk.galeb.booking.common.SiteLocale;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.payment.FakeGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Payment results (bank return, status checks) against a real MySQL with the fake gateway: every
 * path of docs/online-booking.md §8, repeats, late payments and the return racing the status check.
 * A paid order's tickets are issued at once, so a fitting payment ends in ISSUED.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({ TestcontainersConfiguration.class, PaidEventsRecorder.class, CapturedMail.class })
@Testcontainers(disabledWithoutDocker = true)
class PaymentFlowTests {

	static final String SITE = "https://galeb.mk";

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	OrderService orderService;

	@Autowired
	PaymentResults payments;

	@Autowired
	ReconciliationJob reconciliation;

	@Autowired
	FakeGateway fakeGateway;

	@Autowired
	PaidEventsRecorder paidEvents;

	@Autowired
	Clock clock;

	LocalDate travelDate;

	@BeforeEach
	void cleanDatabase() {
		TestDatabase.clean(jdbc);
		paidEvents.clear();
		travelDate = SkopjeTime.today(clock).plusDays(7);
	}

	/** An order of {@code passengers} adults one-way on R1-0530 to Skopje (950 MKD each) */
	CreatedOrder order(int passengers) {
		List<CreateOrderRequest.Passenger> list = new java.util.ArrayList<>();
		for (int i = 0; i < passengers; i++) {
			list.add(new CreateOrderRequest.Passenger("Passenger " + i, PassengerType.ADULT, FareType.ONE_WAY));
		}
		return orderService.create(new CreateOrderRequest("R1-0530", "SKP", travelDate, SiteLocale.EN,
				"customer@example.com", "+38970123456", list, true, null), "127.0.0.1");
	}

	static String gatewayId(CreatedOrder order) {
		return order.gateway().fields().get("orderId");
	}

	/** The fake bank's signed result for the order; {@code amount} in deni, as the bank sends it */
	Map<String, String> result(CreatedOrder order, long amountMinor, boolean approved) {
		return fakeGateway.signedResult(gatewayId(order), Long.toString(amountMinor), "807", approved);
	}

	Map<String, String> result(CreatedOrder order, boolean approved) {
		return result(order, order.amountMkd() * 100L, approved);
	}

	static MockHttpServletRequestBuilder form(String path, Map<String, String> fields) {
		MockHttpServletRequestBuilder request = post(path).contentType(MediaType.APPLICATION_FORM_URLENCODED);
		fields.forEach(request::param);
		return request;
	}

	String orderStatus(CreatedOrder order) {
		return jdbc.sql("SELECT status FROM orders WHERE public_id = ?").param(order.orderId())
			.query(String.class).single();
	}

	Map<String, Object> row(CreatedOrder order) {
		return jdbc.sql("SELECT * FROM orders WHERE public_id = ?").param(order.orderId()).query().singleRow();
	}

	void ageOrder(CreatedOrder order, int createdMinutesAgo, int heldUntilMinutesAgo) {
		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
		jdbc.sql("UPDATE orders SET created_at = ?, held_until = ? WHERE public_id = ?")
			.params(now.minusMinutes(createdMinutesAgo), now.minusMinutes(heldUntilMinutesAgo), order.orderId())
			.update();
	}

	@Nested
	class BankReturn {

		@Test
		void approvalPaysTheOrderAndSendsTheCustomerToTheResultPage() throws Exception {
			CreatedOrder order = order(2);

			mvc.perform(form("/payments/return", result(order, true)))
				.andExpect(status().isSeeOther())
				.andExpect(header().string("Location", SITE + "/en/book/result?order=" + order.orderId()));

			Map<String, Object> row = row(order);
			assertThat(row).containsEntry("status", "ISSUED").containsEntry("gateway_ref", "FAKE-" + gatewayId(order));
			assertThat(row.get("paid_at")).isNotNull();
			assertThat(jdbc.sql("SELECT hash_valid FROM payment_events WHERE kind = 'return'").query(Boolean.class)
				.single()).isTrue();
			assertThat(paidEvents.countFor(order.orderId())).isEqualTo(1);
		}

		@Test
		void declineFailsTheOrder() throws Exception {
			CreatedOrder order = order(1);

			mvc.perform(form("/payments/return", result(order, false)))
				.andExpect(status().isSeeOther())
				.andExpect(header().string("Location", SITE + "/en/book/result?order=" + order.orderId()));

			assertThat(orderStatus(order)).isEqualTo("FAILED");
			assertThat(paidEvents.events()).isEmpty();
		}

		@Test
		void aForgedResultChangesNothing() throws Exception {
			CreatedOrder order = order(1);
			Map<String, String> forged = new HashMap<>(result(order, true));
			forged.put("amount", "100");

			mvc.perform(form("/payments/return", forged))
				.andExpect(status().isSeeOther())
				.andExpect(header().string("Location", SITE + "/mk/book/result?error=payment"));

			assertThat(orderStatus(order)).isEqualTo("PENDING");
			// Only the field names are kept: anyone can post here
			String payload = jdbc.sql("SELECT payload FROM payment_events WHERE kind = 'return' AND hash_valid = FALSE"
					+ " AND order_id IS NULL").query(String.class).single();
			assertThat(payload).contains("\"fieldCount\"").contains("\"amount\"").doesNotContain(forged.get("hash"));
		}

		@Test
		void aResultForAnUnknownOrderGoesToTheErrorPage() throws Exception {
			mvc.perform(form("/payments/return", fakeGateway.signedResult("GLBUNKNOWN", "95000", "807", true)))
				.andExpect(status().isSeeOther())
				.andExpect(header().string("Location", SITE + "/mk/book/result?error=payment"));
		}

		@Test
		void aRepeatedApprovalChangesNothing() throws Exception {
			CreatedOrder order = order(1);
			Map<String, String> approval = result(order, true);

			mvc.perform(form("/payments/return", approval)).andExpect(status().isSeeOther());
			mvc.perform(form("/payments/return", approval))
				.andExpect(status().isSeeOther())
				.andExpect(header().string("Location", SITE + "/en/book/result?order=" + order.orderId()));

			assertThat(orderStatus(order)).isEqualTo("ISSUED");
			assertThat(paidEvents.countFor(order.orderId())).isEqualTo(1);
		}

		@Test
		void aDifferentAmountNeedsReview() throws Exception {
			CreatedOrder order = order(1);

			mvc.perform(form("/payments/return", result(order, 50_000, true))).andExpect(status().isSeeOther());

			Map<String, Object> row = row(order);
			assertThat(row).containsEntry("status", "NEEDS_REVIEW");
			assertThat((String) row.get("review_reason")).contains("500.00").contains("950 MKD");
			assertThat(paidEvents.events()).isEmpty();
		}

		@Test
		void anApprovalAfterADeclineNeedsReview() throws Exception {
			CreatedOrder order = order(1);

			mvc.perform(form("/payments/return", result(order, false)));
			mvc.perform(form("/payments/return", result(order, true)));

			assertThat(orderStatus(order)).isEqualTo("NEEDS_REVIEW");
		}

		@Test
		void aLatePaymentIsAcceptedWhileItsSeatsAreFree() throws Exception {
			CreatedOrder order = order(1);
			ageOrder(order, 30, 15);

			mvc.perform(form("/payments/return", result(order, true)));

			assertThat(orderStatus(order)).isEqualTo("ISSUED");
		}

		@Test
		void aLatePaymentWhoseSeatWasSoldNeedsReview() throws Exception {
			jdbc.sql("INSERT INTO run_quota (run_id, travel_date, capacity) VALUES ('R1-0530', ?, 1)")
				.param(travelDate)
				.update();
			CreatedOrder late = order(1);
			ageOrder(late, 30, 15);
			CreatedOrder other = order(1); // takes the seat the late payer's hold released

			mvc.perform(form("/payments/return", result(late, true)));

			Map<String, Object> row = row(late);
			assertThat(row).containsEntry("status", "NEEDS_REVIEW");
			assertThat((String) row.get("review_reason")).contains("no free online seats");
			assertThat(orderStatus(other)).isEqualTo("PENDING");
		}

	}

	@Nested
	class StatusCheck {

		@Test
		void findsAPaymentWhoseReturnNeverCame() {
			CreatedOrder order = order(1);
			fakeGateway.settle(gatewayId(order), order.amountMkd() * 100L, "807", true);
			ageOrder(order, 11, -4);

			ReconciliationJob.Summary summary = reconciliation.reconcile();

			assertThat(summary.paid).isEqualTo(1);
			assertThat(row(order)).containsEntry("status", "ISSUED").containsEntry("gateway_ref", "FAKE-" + gatewayId(order));
			assertThat(jdbc.sql("SELECT COUNT(*) FROM payment_events WHERE kind = 'status_check'")
				.query(Integer.class).single()).isEqualTo(1);
		}

		@Test
		void failsADeclinedPayment() {
			CreatedOrder order = order(1);
			fakeGateway.settle(gatewayId(order), 0, null, false);
			ageOrder(order, 11, -4);

			reconciliation.reconcile();

			assertThat(orderStatus(order)).isEqualTo("FAILED");
		}

		@Test
		void leavesRecentOrdersAlone() {
			CreatedOrder order = order(1);
			fakeGateway.settle(gatewayId(order), order.amountMkd() * 100L, "807", true);

			reconciliation.reconcile();

			assertThat(orderStatus(order)).isEqualTo("PENDING");
			assertThat(jdbc.sql("SELECT COUNT(*) FROM payment_events WHERE kind = 'status_check'")
				.query(Integer.class).single()).isZero();
		}

		@Test
		void expiresAnOrderTheBankNeverSawOnlyAfterGivingUp() {
			insertOrderUnknownToTheBank("never-paid-order-0000a", "GLBNEVERPAID00000001", 61);
			insertOrderUnknownToTheBank("never-paid-order-0000b", "GLBNEVERPAID00000002", 20);

			ReconciliationJob.Summary summary = reconciliation.reconcile();

			assertThat(summary.expired).isEqualTo(1);
			assertThat(statusOf("never-paid-order-0000a")).isEqualTo("EXPIRED");
			assertThat(statusOf("never-paid-order-0000b")).isEqualTo("PENDING");
		}

		@Test
		void sendsAPaymentTheBankStillCallsPendingToTheOffice() {
			CreatedOrder order = order(1); // the fake bank says PENDING until the page is used
			ageOrder(order, 61, 46);

			reconciliation.reconcile();

			Map<String, Object> row = row(order);
			assertThat(row).containsEntry("status", "NEEDS_REVIEW");
			assertThat((String) row.get("review_reason")).contains("still reports the payment as pending");
		}

		/** An unpaid order in review doesn't keep its seat; when the bank approves after all, it is paid */
		@Test
		void anUnpaidOrderInReviewFreesItsSeatUntilThePaymentArrives() throws Exception {
			jdbc.sql("INSERT INTO run_quota (run_id, travel_date, capacity) VALUES ('R1-0530', ?, 1)")
				.param(travelDate)
				.update();
			CreatedOrder order = order(1);
			ageOrder(order, 61, 46);
			reconciliation.reconcile();
			assertThat(orderStatus(order)).isEqualTo("NEEDS_REVIEW");

			mvc.perform(get("/booking/options").param("run", "R1-0530").param("to", "SKP")
				.param("date", travelDate.toString())).andExpect(jsonPath("$.seatsLeft").value(1));

			mvc.perform(form("/payments/return", result(order, true)));

			Map<String, Object> row = row(order);
			assertThat(row).containsEntry("status", "ISSUED").containsEntry("gateway_ref", "FAKE-" + gatewayId(order));
			assertThat(paidEvents.countFor(order.orderId())).isEqualTo(1);
		}

		@Test
		void aLateApprovalForAnUnpaidOrderInReviewWhoseSeatWasSoldIsRecorded() throws Exception {
			jdbc.sql("INSERT INTO run_quota (run_id, travel_date, capacity) VALUES ('R1-0530', ?, 1)")
				.param(travelDate)
				.update();
			CreatedOrder late = order(1);
			ageOrder(late, 61, 46);
			reconciliation.reconcile();
			order(1); // takes the seat the order in review released

			mvc.perform(form("/payments/return", result(late, true)));

			Map<String, Object> row = row(late);
			assertThat(row).containsEntry("status", "NEEDS_REVIEW").containsEntry("gateway_ref", "FAKE-" + gatewayId(late));
			assertThat(row.get("paid_at")).isNotNull();
			assertThat((String) row.get("review_reason")).contains("no free online seats");
		}

		@Test
		void aDeclineFailsAnUnpaidOrderInReview() throws Exception {
			CreatedOrder order = order(1);
			ageOrder(order, 61, 46);
			reconciliation.reconcile();

			mvc.perform(form("/payments/return", result(order, false)));

			assertThat(orderStatus(order)).isEqualTo("FAILED");
		}

		/** The return and the status check approve the same order at once: it is paid exactly once */
		@Test
		void returnAndStatusCheckRacingPayOnce() throws Exception {
			for (int round = 0; round < 5; round++) {
				CreatedOrder order = order(1);
				Map<String, String> approval = result(order, true);
				// The bank knows of the payment, so the status check finds it too
				fakeGateway.settle(gatewayId(order), order.amountMkd() * 100L, "807", true);
				ageOrder(order, 11, -4);

				CountDownLatch start = new CountDownLatch(1);
				try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
					Future<?> viaReturn = pool.submit(() -> {
						start.await();
						return payments.handleReturn(approval);
					});
					Future<?> viaCheck = pool.submit(() -> {
						start.await();
						return reconciliation.reconcile();
					});
					start.countDown();
					viaReturn.get();
					viaCheck.get();
				}

				assertThat(orderStatus(order)).isEqualTo("ISSUED");
				assertThat(paidEvents.countFor(order.orderId())).isEqualTo(1);
			}
		}

		void insertOrderUnknownToTheBank(String publicId, String gatewayOrderId, int createdMinutesAgo) {
			LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
			jdbc.sql("""
					INSERT INTO orders (public_id, run_id, route_id, to_city, travel_date, departure_time, email, phone,
					                    locale, amount_mkd, status, gateway, gateway_order_id, held_until, created_at)
					VALUES (?, 'R1-0530', 'R1', 'SKP', ?, '05:30', 'x@example.com', '070000000',
					        'mk', 950, 'PENDING', 'fake', ?, ?, ?)""")
				.params(publicId, travelDate, gatewayOrderId, now.minusMinutes(createdMinutesAgo - 15),
						now.minusMinutes(createdMinutesAgo))
				.update();
		}

		String statusOf(String publicId) {
			return jdbc.sql("SELECT status FROM orders WHERE public_id = ?").param(publicId).query(String.class)
				.single();
		}

	}

	@Nested
	class OrderStatusPage {

		@Test
		void showsAPendingOrderWithItsHold() throws Exception {
			CreatedOrder order = order(2);

			mvc.perform(get("/orders/" + order.orderId()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("PENDING"))
				.andExpect(jsonPath("$.run").value("R1-0530"))
				.andExpect(jsonPath("$.departureTime").value("05:30"))
				.andExpect(jsonPath("$.arrivalTime").value("08:30"))
				.andExpect(jsonPath("$.amountMkd").value(1900))
				.andExpect(jsonPath("$.emailMasked").value("c••••••r@example.com"))
				.andExpect(jsonPath("$.heldUntil").exists())
				.andExpect(jsonPath("$.passengers.length()").value(2))
				.andExpect(jsonPath("$.passengers[0].type").value("adult"))
				.andExpect(jsonPath("$.passengers[0].fare").value("one_way"))
				.andExpect(jsonPath("$.tickets").doesNotExist())
				.andExpect(jsonPath("$.pdfUrl").doesNotExist())
				.andExpect(jsonPath("$.emailStatus").doesNotExist());
		}

		@Test
		void showsAPaidOrderWithItsTicketsAndNoHold() throws Exception {
			CreatedOrder order = order(1);
			mvc.perform(form("/payments/return", result(order, true)));

			mvc.perform(get("/orders/" + order.orderId()))
				.andExpect(jsonPath("$.status").value("ISSUED"))
				.andExpect(jsonPath("$.heldUntil").doesNotExist())
				.andExpect(jsonPath("$.tickets.length()").value(1))
				.andExpect(jsonPath("$.pdfUrl").value("http://localhost:8080/orders/" + order.orderId() + "/tickets.pdf"));
		}

		@Test
		void unknownOrderIsNotFound() throws Exception {
			mvc.perform(get("/orders/AAAAAAAAAAAAAAAAAAAAAA"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error").value("ORDER_NOT_FOUND"));
		}

	}

	@Nested
	class FakeBankPage {

		@Test
		void showsTheOrderWithApproveAndDecline() throws Exception {
			CreatedOrder order = order(1);

			mvc.perform(form("/dev/fake-gateway", order.gateway().fields()))
				.andExpect(status().isOk())
				.andExpect(content().string(org.hamcrest.Matchers.containsString("Approve payment")))
				.andExpect(content().string(org.hamcrest.Matchers.containsString("950")))
				.andExpect(content().string(org.hamcrest.Matchers.containsString("FAKE-" + gatewayId(order))));
		}

		@Test
		void refusesAFormItDidNotSign() throws Exception {
			CreatedOrder order = order(1);
			Map<String, String> forged = new HashMap<>(order.gateway().fields());
			forged.put("amount", "100");

			mvc.perform(form("/dev/fake-gateway", forged)).andExpect(status().isBadRequest());
		}

	}

}
