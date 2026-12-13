package mk.galeb.booking.staff.admin;

import static mk.galeb.booking.StaffTestSupport.adult;
import static mk.galeb.booking.StaffTestSupport.student;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import mk.galeb.booking.CapturedMail;
import mk.galeb.booking.PaidEventsRecorder;
import mk.galeb.booking.StaffTestSupport;
import mk.galeb.booking.TestDatabase;
import mk.galeb.booking.TestcontainersConfiguration;
import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.common.SiteLocale;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.order.CreateOrderRequest;
import mk.galeb.booking.order.CreatedOrder;
import mk.galeb.booking.order.OrderService;
import mk.galeb.booking.payment.FakeGateway;
import mk.galeb.booking.quota.QuotaService;
import mk.galeb.booking.staff.StaffAccounts;
import mk.galeb.booking.staff.StaffRole;
import mk.galeb.booking.staff.StaffUser;
import mk.galeb.booking.staff.scan.ScanResult;
import mk.galeb.booking.staff.scan.ScanService;
import org.awaitility.Awaitility;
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
import org.testcontainers.junit.jupiter.Testcontainers;

/** The office's tools against a real MySQL: orders, tickets, seats, passenger lists, the morning report. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({ TestcontainersConfiguration.class, PaidEventsRecorder.class, CapturedMail.class })
@Testcontainers(disabledWithoutDocker = true)
class AdminTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	OrderService orderService;

	@Autowired
	FakeGateway fakeGateway;

	@Autowired
	StaffAccounts accounts;

	@Autowired
	ScanService scans;

	@Autowired
	QuotaService quota;

	@Autowired
	DailyReport dailyReport;

	@Autowired
	CapturedMail.Outbox outbox;

	@Autowired
	Clock clock;

	StaffTestSupport support;

	StaffUser admin;

	StaffUser driver;

	LocalDate today;

	LocalDate bookable;

	@BeforeEach
	void setUp() {
		TestDatabase.clean(jdbc);
		outbox.clear();
		support = new StaffTestSupport(orderService, fakeGateway, mvc, jdbc, accounts);
		admin = support.staff("office", StaffRole.ADMIN);
		driver = support.staff("driver", StaffRole.DRIVER);
		today = SkopjeTime.today(clock);
		bookable = today.plusDays(7);
	}

	CreatedOrder issuedToday() throws Exception {
		return support.issued("R1-0530", "SKP", bookable, today, adult("Ана Петровска", FareType.RETURN),
				student("Марко Марковски"));
	}

	String orderStatus(CreatedOrder order) {
		return jdbc.sql("SELECT status FROM orders WHERE public_id = ?").param(order.orderId()).query(String.class).single();
	}

	/** A paid order the payment check held for review (e.g. no seat was left when the late payment came) */
	CreatedOrder heldForReview(boolean paid) {
		CreatedOrder order = orderService.create(new CreateOrderRequest("R1-0530", "SKP", bookable, SiteLocale.MK,
				"review@example.com", "+38970123456", java.util.List.of(adult("Ана Петровска", FareType.ONE_WAY)), true,
				null), "127.0.0.1");
		jdbc.sql("UPDATE orders SET status = 'NEEDS_REVIEW', review_reason = 'No seats left', paid_at = ? WHERE public_id = ?")
			.params(paid ? LocalDateTime.now(clock.withZone(ZoneOffset.UTC)) : null, order.orderId())
			.update();
		return order;
	}

	@Nested
	class Orders {

		@Test
		void refundVoidsTheTicketsAndFreesTheSeats() throws Exception {
			CreatedOrder order = issuedToday();
			String token = support.tokens(order).getFirst();
			assertThat(quota.seats("R1-0530", today).taken()).isEqualTo(2);

			mvc.perform(post("/staff/orders/" + order.orderId() + "/refund").param("confirmed", "true")
				.with(user(admin)).with(csrf()))
				.andExpect(redirectedUrl("/staff/orders/" + order.orderId()))
				.andExpect(flash().attributeExists("notice"));

			assertThat(orderStatus(order)).isEqualTo("REFUNDED");
			assertThat(jdbc.sql("SELECT COUNT(*) FROM tickets WHERE status = 'VOID'").query(Integer.class).single()).isEqualTo(2);
			assertThat(jdbc.sql("SELECT payload FROM payment_events WHERE kind = 'refund'").query(String.class).single())
				.contains("office");
			assertThat(quota.seats("R1-0530", today).taken()).isZero();
			assertThat(scans.scan(token, "R1-0530", today, driver.id()).result()).isEqualTo(ScanResult.Outcome.VOID);
		}

		@Test
		void refundNeedsTheConfirmation() throws Exception {
			CreatedOrder order = issuedToday();

			mvc.perform(post("/staff/orders/" + order.orderId() + "/refund").with(user(admin)).with(csrf()))
				.andExpect(flash().attributeExists("error"));
			assertThat(orderStatus(order)).isEqualTo("ISSUED");
		}

		@Test
		void onlyPaidOrdersCanBeRefunded() throws Exception {
			CreatedOrder order = heldForReview(false);

			mvc.perform(post("/staff/orders/" + order.orderId() + "/refund").param("confirmed", "true")
				.with(user(admin)).with(csrf()))
				.andExpect(flash().attribute("error", org.hamcrest.Matchers.containsString("состојба")));
			assertThat(orderStatus(order)).isEqualTo("NEEDS_REVIEW");
		}

		@Test
		void aReviewedPaidOrderGetsItsTickets() throws Exception {
			CreatedOrder order = heldForReview(true);

			mvc.perform(post("/staff/orders/" + order.orderId() + "/issue").with(user(admin)).with(csrf()))
				.andExpect(flash().attributeExists("notice"));

			assertThat(orderStatus(order)).isEqualTo("ISSUED");
			assertThat(support.tokens(order)).hasSize(1);
			outbox.awaitTo("review@example.com", 1);
		}

		@Test
		void anUnpaidOrderInReviewCanBeClosed() throws Exception {
			CreatedOrder order = heldForReview(false);

			mvc.perform(post("/staff/orders/" + order.orderId() + "/issue").with(user(admin)).with(csrf()))
				.andExpect(flash().attributeExists("error"));
			mvc.perform(post("/staff/orders/" + order.orderId() + "/cancel").param("confirmed", "true")
				.with(user(admin)).with(csrf()))
				.andExpect(flash().attributeExists("notice"));

			assertThat(orderStatus(order)).isEqualTo("CANCELLED");
		}

		@Test
		void resendToACorrectedAddress() throws Exception {
			CreatedOrder order = issuedToday();

			mvc.perform(post("/staff/orders/" + order.orderId() + "/resend").param("email", " Ana.Fixed@Example.com ")
				.with(user(admin)).with(csrf()))
				.andExpect(flash().attributeExists("notice"));

			outbox.awaitTo("ana.fixed@example.com", 1);
			assertThat(jdbc.sql("SELECT email FROM orders WHERE public_id = ?").param(order.orderId()).query(String.class).single())
				.isEqualTo("ana.fixed@example.com");
		}

		@Test
		void resendRefusesABadAddress() throws Exception {
			CreatedOrder order = issuedToday();

			mvc.perform(post("/staff/orders/" + order.orderId() + "/resend").param("email", "not an address")
				.with(user(admin)).with(csrf()))
				.andExpect(flash().attributeExists("error"));
		}

		@Test
		void voidOneTicket() throws Exception {
			CreatedOrder order = issuedToday();
			String ticketNo = support.ticketNumbers(order).getFirst();

			mvc.perform(post("/staff/tickets/" + ticketNo + "/void").param("order", order.orderId())
				.with(user(admin)).with(csrf()))
				.andExpect(flash().attributeExists("notice"));
			mvc.perform(post("/staff/tickets/" + ticketNo + "/void").param("order", order.orderId())
				.with(user(admin)).with(csrf()))
				.andExpect(flash().attribute("error", org.hamcrest.Matchers.containsString("веќе")));

			assertThat(scans.scan(ticketNo, "R1-0530", today, driver.id()).result()).isEqualTo(ScanResult.Outcome.VOID);
			assertThat(orderStatus(order)).isEqualTo("ISSUED");
		}

		@Test
		void searchByTicketNumberOrName() throws Exception {
			CreatedOrder order = issuedToday();
			String ticketNo = support.ticketNumbers(order).getFirst();

			for (String q : new String[] { ticketNo.toLowerCase(), "петров", order.orderId() }) {
				String page = mvc.perform(get("/staff/orders").param("q", q).with(user(admin)))
					.andExpect(status().isOk())
					.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
				assertThat(page).as(q).contains(order.orderId());
			}
			String none = mvc.perform(get("/staff/orders").param("q", "%").with(user(admin)))
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
			assertThat(none).doesNotContain(order.orderId());
		}

		@Test
		void theOrderPage() throws Exception {
			CreatedOrder order = issuedToday();

			String page = mvc.perform(get("/staff/orders/" + order.orderId()).with(user(admin)))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
			assertThat(page).contains("Ана Петровска", support.ticketNumbers(order).getFirst(), "Скопје", "ISSUED");
			mvc.perform(get("/staff/orders/nothing").with(user(admin))).andExpect(status().isNotFound());
		}

		@Test
		void csvForTheBankStatement() throws Exception {
			CreatedOrder order = issuedToday();

			byte[] csv = mvc.perform(get("/staff/orders").param("format", "csv")
				.param("paidFrom", today.toString()).param("paidTo", today.toString()).with(user(admin)))
				.andExpect(status().isOk())
				.andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("galeb-orders.csv")))
				.andReturn().getResponse().getContentAsByteArray();
			String text = new String(csv, StandardCharsets.UTF_8);
			assertThat(text).startsWith("﻿Креирана;").contains(order.orderId(), "\"ISSUED\"");
			assertThat(OrdersCsv.cell("=HYPERLINK(\"x\")")).isEqualTo("\"'=HYPERLINK(\"\"x\"\")\"");
			assertThat(OrdersCsv.cell("+38970")).isEqualTo("\"'+38970\"");
		}

	}

	@Nested
	class Departures {

		@Test
		void changeSeatsAndCloseSales() throws Exception {
			mvc.perform(post("/staff/quota").param("run", "R1-0530").param("date", bookable.toString())
				.param("capacity", "4").param("salesClosed", "true").with(user(admin)).with(csrf()))
				.andExpect(redirectedUrl("/staff/departures?date=" + bookable))
				.andExpect(flash().attributeExists("notice"));

			assertThat(quota.seats("R1-0530", bookable)).isEqualTo(new QuotaService.DepartureSeats(4, 0, true, true, null, null));
			mvc.perform(get("/booking/options").param("run", "R1-0530").param("to", "SKP").param("date", bookable.toString()))
				.andExpect(jsonPath("$.closedReason").value("SALES_CLOSED"));
		}

		@Test
		void refusesImpossibleQuotas() throws Exception {
			mvc.perform(post("/staff/quota").param("run", "R1-0530").param("date", bookable.toString())
				.param("capacity", "100").with(user(admin)).with(csrf()))
				.andExpect(flash().attributeExists("error"));
			mvc.perform(post("/staff/quota").param("run", "R2-0800").param("date", bookable.toString())
				.param("capacity", "5").with(user(admin)).with(csrf()))
				.andExpect(flash().attributeExists("error"));
			assertThat(quota.seats("R1-0530", bookable).changed()).isFalse();
		}

		@Test
		void thePage() throws Exception {
			String page = mvc.perform(get("/staff/departures").param("date", bookable.toString()).with(user(admin)))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
			assertThat(page).contains("R1-0530", "R9-1000").doesNotContain("R2-0800");
		}

	}

	@Nested
	class PassengerLists {

		@Test
		void fromOhridEveryoneBookedWithWhoBoarded() throws Exception {
			CreatedOrder order = issuedToday();
			scans.scan(support.tokens(order).getFirst(), "R1-0530", today, driver.id());

			mvc.perform(get("/staff/manifest").param("format", "json").param("run", "R1-0530")
				.param("date", today.toString()).with(user(driver)).accept(MediaType.APPLICATION_JSON))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.passengers.length()").value(2))
				.andExpect(jsonPath("$.passengers[?(@.name == 'Ана Петровска')].scannedAt").isNotEmpty())
				.andExpect(jsonPath("$.passengers[?(@.name == 'Марко Марковски')].scannedAt").value(org.hamcrest.Matchers.contains((Object) null)));

			String page = mvc.perform(get("/staff/manifest").param("run", "R1-0530").param("date", today.toString())
				.with(user(driver)))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
			assertThat(page).contains("Ана Петровска", "Марко Марковски", "2</span> со билет", "1</span> скенирани");
		}

		@Test
		void backToOhridTheReturnsScannedOnIt() throws Exception {
			CreatedOrder order = support.issued("R1-0530", "SKP", bookable, today.minusDays(3),
					adult("Ана Петровска", FareType.RETURN));
			scans.scan(support.tokens(order).getFirst(), "R2-0800", today, driver.id());

			mvc.perform(get("/staff/manifest").param("format", "json").param("run", "R2-0800")
				.param("date", today.toString()).with(user(driver)).accept(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.passengers.length()").value(1))
				.andExpect(jsonPath("$.run.fromOhrid").value(false));
		}

	}

	@Test
	void morningReport() throws Exception {
		issuedToday();
		heldForReview(true);

		String text = dailyReport.send(today);

		assertThat(text).contains("R1-0530): 2 / 10", "Orders waiting for review: 1", "No seats left");
		Awaitility.await().until(() -> !outbox.to("info@galeb.mk").isEmpty());
		assertThat(outbox.to("info@galeb.mk").getFirst().getSubject()).contains("report for " + today);
	}

}
