package mk.galeb.booking.staff.scan;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static mk.galeb.booking.StaffTestSupport.adult;
import static mk.galeb.booking.StaffTestSupport.student;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.LocalDate;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import mk.galeb.booking.CapturedMail;
import mk.galeb.booking.PaidEventsRecorder;
import mk.galeb.booking.StaffTestSupport;
import mk.galeb.booking.TestDatabase;
import mk.galeb.booking.TestcontainersConfiguration;
import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.config.BookingProperties;
import mk.galeb.booking.order.CreatedOrder;
import mk.galeb.booking.order.OrderService;
import mk.galeb.booking.payment.FakeGateway;
import mk.galeb.booking.staff.StaffAccounts;
import mk.galeb.booking.staff.StaffRole;
import mk.galeb.booking.staff.StaffUser;
import mk.galeb.booking.staff.admin.DailyReport;
import mk.galeb.booking.staff.scan.ScanResult.Outcome;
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

/** The scanner's decisions (docs/online-booking.md §11) against a real MySQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({ TestcontainersConfiguration.class, PaidEventsRecorder.class, CapturedMail.class })
@Testcontainers(disabledWithoutDocker = true)
class ScanServiceTests {

	@Autowired
	ScanService scans;

	@Autowired
	OrderService orderService;

	@Autowired
	FakeGateway fakeGateway;

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	StaffAccounts accounts;

	@Autowired
	Clock clock;

	StaffTestSupport support;

	LocalDate today;

	LocalDate bookable;

	int driver;

	@BeforeEach
	void setUp() {
		TestDatabase.clean(jdbc);
		support = new StaffTestSupport(orderService, fakeGateway, mvc, jdbc, accounts);
		today = SkopjeTime.today(clock);
		bookable = today.plusDays(7);
		driver = support.staff("driver", StaffRole.DRIVER).id();
	}

	/** Ана, adult return Ohrid → Skopje via Kičevo on R1-0530 today */
	CreatedOrder skopjeToday() throws Exception {
		return support.issued("R1-0530", "SKP", bookable, today, adult("Ана Петровска", FareType.RETURN));
	}

	String token(CreatedOrder order) {
		return support.tokens(order).getFirst();
	}

	@Nested
	class Outbound {

		@Test
		void validOnceThenAlreadyUsed() throws Exception {
			String token = token(skopjeToday());

			ScanResult first = scans.scan(token, "R1-0530", today, driver);
			assertThat(first.result()).isEqualTo(Outcome.VALID);
			assertThat(first.name()).isEqualTo("Ана Петровска");
			assertThat(first.leg()).isEqualTo("outbound");
			assertThat(first.toName()).isEqualTo("Скопје");
			assertThat(first.checkId()).isFalse();

			ScanResult second = scans.scan(token, "R1-0530", today, driver);
			assertThat(second.result()).isEqualTo(Outcome.ALREADY_USED);
			assertThat(second.usedRun()).isEqualTo("R1-0530");
			assertThat(second.usedDate()).isEqualTo(today);
			assertThat(second.usedAt()).isNotNull();

			Map<String, Object> coupon = jdbc.sql("SELECT * FROM ticket_coupons WHERE leg = 'outbound'").query().singleRow();
			assertThat(coupon).containsEntry("used_run_id", "R1-0530").containsEntry("used_by_staff_id", (long) driver);
		}

		@Test
		void ticketNumberTypedByHand() throws Exception {
			CreatedOrder order = skopjeToday();
			String typed = support.ticketNumbers(order).getFirst().substring(2).toLowerCase();

			assertThat(scans.scan(" " + typed.substring(0, 4) + " " + typed.substring(4), "R1-0530", today, driver)
				.result()).isEqualTo(Outcome.VALID);
		}

		@Test
		void anotherRunIsWrongRun() throws Exception {
			ScanResult result = scans.scan(token(skopjeToday()), "R1-1045", today, driver);

			assertThat(result.result()).isEqualTo(Outcome.WRONG_RUN);
			assertThat(result.bookedRun()).isEqualTo("R1-0530");
			assertThat(result.bookedDate()).isEqualTo(today);
		}

		@Test
		void anotherDayIsWrongDate() throws Exception {
			CreatedOrder tomorrow = support.issued("R1-0530", "SKP", bookable, today.plusDays(1),
					adult("Ана Петровска", FareType.ONE_WAY));

			ScanResult result = scans.scan(token(tomorrow), "R1-0530", today, driver);

			assertThat(result.result()).isEqualTo(Outcome.WRONG_DATE);
			assertThat(result.bookedDate()).isEqualTo(today.plusDays(1));
		}

		@Test
		void voidTicket() throws Exception {
			CreatedOrder order = skopjeToday();
			jdbc.sql("UPDATE tickets SET status = 'VOID'").update();

			assertThat(scans.scan(token(order), "R1-0530", today, driver).result()).isEqualTo(Outcome.VOID);
		}

		@Test
		void studentsAndChildrenShowCheckId() throws Exception {
			CreatedOrder order = support.issued("R1-0530", "SKP", bookable, today, student("Марко Марковски"));

			assertThat(scans.scan(token(order), "R1-0530", today, driver).checkId()).isTrue();
		}

		@Test
		void twoPhonesAtOnceOneValid() throws Exception {
			String token = token(skopjeToday());
			CountDownLatch start = new CountDownLatch(1);
			Callable<Outcome> scan = () -> {
				start.await();
				return scans.scan(token, "R1-0530", today, driver).result();
			};
			try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
				Future<Outcome> a = pool.submit(scan);
				Future<Outcome> b = pool.submit(scan);
				start.countDown();
				assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(Outcome.VALID, Outcome.ALREADY_USED);
			}
		}

	}

	@Nested
	class Invalid {

		@Test
		void forgedToken() throws Exception {
			String token = token(skopjeToday());
			// Another signature for the same ticket id
			char last = token.charAt(token.length() - 5);
			String forged = token.substring(0, token.length() - 5) + (last == 'A' ? 'B' : 'A') + token.substring(token.length() - 4);

			assertThat(scans.scan(forged, "R1-0530", today, driver).result()).isEqualTo(Outcome.INVALID);
		}

		@Test
		void unknownOrUnreadable() {
			assertThat(scans.scan("GL22222222", "R1-0530", today, driver).result()).isEqualTo(Outcome.INVALID);
			assertThat(scans.scan("https://example.com", "R1-0530", today, driver).result()).isEqualTo(Outcome.INVALID);
			assertThat(scans.scan("", "R1-0530", today, driver)).isEqualTo(ScanResult.invalid());
		}

		@Test
		void onlyTodayOrYesterday() {
			assertThatThrownBy(() -> scans.scan("GL22222222", "R1-0530", today.minusDays(2), driver))
				.isInstanceOf(BookingException.class)
				.hasFieldOrPropertyWithValue("code", "DATE_NOT_ALLOWED");
			assertThatThrownBy(() -> scans.scan("GL22222222", "R1-0530", today.plusDays(1), driver))
				.hasFieldOrPropertyWithValue("code", "DATE_NOT_ALLOWED");
			// A scanner left open overnight can't check this morning's tickets against yesterday
			assertThatThrownBy(() -> scans.scan("GL22222222", "R1-0530", today.minusDays(1), driver))
				.hasFieldOrPropertyWithValue("code", "DATE_NOT_ALLOWED");
			// Yesterday's overnight runs are still on the road
			assertThat(scans.scan("GL22222222", "R4-2130", today.minusDays(1), driver).result())
				.isEqualTo(Outcome.INVALID);
		}

		@Test
		void unknownRun() {
			assertThatThrownBy(() -> scans.scan("GL22222222", "R99-0000", today, driver))
				.hasFieldOrPropertyWithValue("code", "UNKNOWN_RUN");
		}

	}

	@Nested
	class Return {

		/** Bought for last week, so the return part is valid today */
		CreatedOrder boughtEarlier(String run, String to, mk.galeb.booking.order.CreateOrderRequest.Passenger passenger)
				throws Exception {
			return support.issued(run, to, bookable, today.minusDays(7), passenger);
		}

		@Test
		void skopjeViaKicevoComesBackOnR2() throws Exception {
			String token = token(boughtEarlier("R1-0530", "SKP", adult("Ана Петровска", FareType.RETURN)));

			ScanResult result = scans.scan(token, "R2-0800", today, driver);
			assertThat(result.result()).isEqualTo(Outcome.VALID);
			assertThat(result.leg()).isEqualTo("return");
			assertThat(scans.scan(token, "R2-1630", today, driver).result()).isEqualTo(Outcome.ALREADY_USED);
		}

		@Test
		void skopjeViaKicevoNotOnTheBitolaRuns() throws Exception {
			String token = token(boughtEarlier("R1-0530", "SKP", adult("Ана Петровска", FareType.RETURN)));

			assertThat(scans.scan(token, "R10-1630", today, driver).result()).isEqualTo(Outcome.WRONG_RUN);
			assertThat(scans.scan(token, "R6-2130", today, driver).result()).isEqualTo(Outcome.WRONG_RUN);
			// Refused scans don't use it up
			assertThat(scans.scan(token, "R2-0800", today, driver).result()).isEqualTo(Outcome.VALID);
		}

		@Test
		void skopjeViaBitolaComesBackOnR10AndR6NotR2() throws Exception {
			String first = token(boughtEarlier("R9-1000", "SKPBIT", student("Марко Марковски")));
			String second = token(boughtEarlier("R9-1000", "SKPBIT", student("Ива Ивановска")));

			assertThat(scans.scan(first, "R2-0800", today, driver).result()).isEqualTo(Outcome.WRONG_RUN);
			assertThat(scans.scan(first, "R10-1630", today, driver).result()).isEqualTo(Outcome.VALID);
			assertThat(scans.scan(second, "R6-2130", today.minusDays(1), driver).result()).isEqualTo(Outcome.VALID);
		}

		@Test
		void skopjeBookedOnTheBitolaRunIsStoredAsViaBitola() throws Exception {
			// The website asks for "SKP"; on R9 that is the Skopje stop with the Ohrid fare, SKPBIT
			CreatedOrder order = boughtEarlier("R9-1000", "SKP", student("Марко Марковски"));
			assertThat(jdbc.sql("SELECT to_city FROM orders").query(String.class).single()).isEqualTo("SKPBIT");

			String token = token(order);
			assertThat(scans.scan(token, "R2-0800", today, driver).result()).isEqualTo(Outcome.WRONG_RUN);
			assertThat(scans.scan(token, "R10-1630", today, driver).result()).isEqualTo(Outcome.VALID);
		}

		@Test
		void oneWayHasNoWayBack() throws Exception {
			String token = token(boughtEarlier("R1-0530", "SKP", adult("Ана Петровска", FareType.ONE_WAY)));

			ScanResult result = scans.scan(token, "R2-0800", today, driver);
			assertThat(result.result()).isEqualTo(Outcome.WRONG_RUN);
			assertThat(result.bookedRun()).isEqualTo("R1-0530");
		}

		@Test
		void beforeTheOutboundDateIsWrongDate() throws Exception {
			CreatedOrder order = support.issued("R1-0530", "SKP", bookable, today.plusDays(1),
					adult("Ана Петровска", FareType.RETURN));

			ScanResult result = scans.scan(token(order), "R2-0800", today, driver);
			assertThat(result.result()).isEqualTo(Outcome.WRONG_DATE);
			assertThat(result.validFrom()).isEqualTo(today.plusDays(1));
		}

		@Test
		void afterItsLastDayIsExpired() throws Exception {
			CreatedOrder order = boughtEarlier("R1-0530", "SKP", adult("Ана Петровска", FareType.RETURN));
			support.moveTo(order, today.minusDays(40), today.minusDays(1));

			ScanResult result = scans.scan(token(order), "R2-0800", today, driver);
			assertThat(result.result()).isEqualTo(Outcome.EXPIRED);
			assertThat(result.validUntil()).isEqualTo(today.minusDays(1));
		}

		@Test
		void theOutboundPartIsNotTheReturn() throws Exception {
			// Scanning the outbound bus again after the return was used: still its own part
			String token = token(skopjeToday());
			assertThat(scans.scan(token, "R2-0800", today, driver).result()).isEqualTo(Outcome.VALID);
			assertThat(scans.scan(token, "R1-0530", today, driver).result()).isEqualTo(Outcome.VALID);
		}

	}

	@Nested
	class Offline {

		@Autowired
		DailyReport dailyReport;

		String id() {
			return UUID.randomUUID().toString();
		}

		Map<String, Object> outboundCoupon() {
			return jdbc.sql("SELECT * FROM ticket_coupons WHERE leg = 'outbound'").query().singleRow();
		}

		@Test
		void theSameScanSentTwiceUsesTheTicketOnce() throws Exception {
			String token = token(skopjeToday());
			String scanId = id();

			ScanService.Origin live = new ScanService.Origin(scanId, null);
			assertThat(scans.scan(token, "R1-0530", today, driver, live).result()).isEqualTo(Outcome.VALID);
			// Its answer was lost on a weak signal, so the phone sends it again
			assertThat(scans.scan(token, "R1-0530", today, driver, live).result()).isEqualTo(Outcome.VALID);
			// Another scan of the same ticket is a second use
			assertThat(scans.scan(token, "R1-0530", today, driver, new ScanService.Origin(id(), null)).result())
				.isEqualTo(Outcome.ALREADY_USED);
			assertThat(scans.scan(token, "R1-0530", today, driver).result()).isEqualTo(Outcome.ALREADY_USED);
			assertThat(outboundCoupon()).containsEntry("used_scan_id", scanId).containsEntry("used_offline", false);
		}

		@Test
		void aQueuedScanIsJudgedAsOfWhenItWasMade() throws Exception {
			LocalDate yesterday = today.minusDays(1);
			String token = token(support.issued("R1-0530", "SKP", bookable, yesterday,
					adult("Ана Петровска", FareType.RETURN)));
			Instant lateLastNight = today.atStartOfDay(SkopjeTime.ZONE).minusMinutes(10).toInstant();
			// Live, yesterday's morning bus can't be scanned any more
			assertThatThrownBy(() -> scans.scan(token, "R1-0530", yesterday, driver))
				.hasFieldOrPropertyWithValue("code", "DATE_NOT_ALLOWED");

			String scanId = id();
			ScanResult result = scans.scan(token, "R1-0530", yesterday, driver,
					new ScanService.Origin(scanId, lateLastNight));

			assertThat(result.result()).isEqualTo(Outcome.VALID);
			assertThat(outboundCoupon()).containsEntry("used_at", LocalDateTime.ofInstant(lateLastNight, ZoneOffset.UTC))
				.containsEntry("used_offline", true);
			assertThat(jdbc.sql("SELECT result FROM offline_scans WHERE scan_id = ?").param(scanId)
				.query(String.class).single()).isEqualTo("VALID");
			assertThat(dailyReport.send(today.plusDays(1)))
				.contains("Scanned without a connection, recorded later: 1 (driver 1)")
				.doesNotContain("refused when it reached the server");
		}

		@Test
		void onlyAQrCodeCanBeScannedOffline() throws Exception {
			CreatedOrder order = skopjeToday();
			String typed = support.ticketNumbers(order).getFirst();

			assertThatThrownBy(() -> scans.scan(typed, "R1-0530", today, driver,
					new ScanService.Origin(id(), clock.instant().minus(Duration.ofMinutes(5)))))
				.hasFieldOrPropertyWithValue("code", "INVALID_INPUT");
			assertThat(outboundCoupon()).containsEntry("used_at", null);
			assertThat(jdbc.sql("SELECT COUNT(*) FROM offline_scans").query(Integer.class).single()).isZero();
			// Live, the typed number still works
			assertThat(scans.scan(typed, "R1-0530", today, driver, new ScanService.Origin(id(), null)).result())
				.isEqualTo(Outcome.VALID);
		}

		@Test
		void aQueuedScanFromTheFutureOrTooLongAgoIsRefused() throws Exception {
			String token = token(skopjeToday());
			Instant now = clock.instant();
			assertThatThrownBy(() -> scans.scan(token, "R1-0530", today, driver,
					new ScanService.Origin(id(), now.plus(Duration.ofHours(1)))))
				.hasFieldOrPropertyWithValue("code", "DATE_NOT_ALLOWED");
			assertThatThrownBy(() -> scans.scan(token, "R1-0530", today, driver,
					new ScanService.Origin(id(), now.minus(Duration.ofHours(40)))))
				.hasFieldOrPropertyWithValue("code", "DATE_NOT_ALLOWED");
			// A phone clock a minute ahead is fine, and the use is dated now, not in the future
			assertThat(scans.scan(token, "R1-0530", today, driver,
					new ScanService.Origin(id(), now.plus(Duration.ofMinutes(1)))).result()).isEqualTo(Outcome.VALID);
			// (DATETIME keeps whole seconds, rounded: allow for that, not for the minute)
			assertThat((LocalDateTime) outboundCoupon().get("used_at"))
				.isBefore(LocalDateTime.ofInstant(clock.instant().plusSeconds(2), ZoneOffset.UTC));
		}

		@Test
		void aQueuedScanSentAgainOrRescannedIsOneUse() throws Exception {
			String token = token(skopjeToday());
			String scanId = id();
			ScanService.Origin queued = new ScanService.Origin(scanId, clock.instant().minus(Duration.ofMinutes(5)));

			// The driver scans again once the signal is back (the page sends the queued scan), and
			// the background sender sends it too
			assertThat(scans.scan(token, "R1-0530", today, driver, queued).result()).isEqualTo(Outcome.VALID);
			assertThat(scans.scan(token, "R1-0530", today, driver, queued).result()).isEqualTo(Outcome.VALID);

			assertThat(jdbc.sql("SELECT result FROM offline_scans").query(String.class).list()).containsExactly("VALID");
			assertThat(dailyReport.send(today.plusDays(1))).doesNotContain("refused when it reached the server");
		}

		@Test
		void aQueuedScanTooOldToRecordStillReachesTheOffice() throws Exception {
			CreatedOrder order = skopjeToday();
			String scanId = id();
			assertThatThrownBy(() -> scans.scan(token(order), "R1-0530", today, driver,
					new ScanService.Origin(scanId, clock.instant().minus(Duration.ofHours(40)))))
				.hasFieldOrPropertyWithValue("code", "DATE_NOT_ALLOWED");

			assertThat(outboundCoupon()).containsEntry("used_at", null);
			assertThat(jdbc.sql("SELECT result FROM offline_scans WHERE scan_id = ?").param(scanId)
				.query(String.class).single()).isEqualTo("DATE_NOT_ALLOWED");
			assertThat(dailyReport.send(today.plusDays(1)))
				.contains(support.ticketNumbers(order).getFirst() + " on R1-0530 " + today + ": DATE_NOT_ALLOWED (driver)");
		}

		@Test
		void aQueuedScanRefusedLaterIsRecordedForTheOffice() throws Exception {
			CreatedOrder order = skopjeToday();
			String token = token(order);
			assertThat(scans.scan(token, "R1-0530", today, driver).result()).isEqualTo(Outcome.VALID);
			Map<String, Object> used = outboundCoupon();

			ScanResult late = scans.scan(token, "R1-0530", today, driver,
					new ScanService.Origin(id(), clock.instant().minus(Duration.ofMinutes(20))));

			assertThat(late.result()).isEqualTo(Outcome.ALREADY_USED);
			assertThat(outboundCoupon()).as("the first use stays").isEqualTo(used);
			assertThat(dailyReport.send(today.plusDays(1)))
				.contains("Scanned without a connection, refused when it reached the server: 1",
						support.ticketNumbers(order).getFirst() + " on R1-0530 " + today + ": ALREADY_USED (driver)");
		}

		@Test
		void theScannerTakesQueuedScansAndKnowsTheKeys() throws Exception {
			String token = token(skopjeToday());
			StaffUser user = (StaffUser) accounts.loadUserByUsername("driver");
			String scanId = id();
			String body = """
					{"token":"%s","run":"R1-0530","date":"%s","scanId":"%s","scannedAt":"%s"}"""
				.formatted(token, today, scanId, clock.instant().minus(Duration.ofMinutes(3)));
			mvc.perform(post("/staff/scan").contentType(MediaType.APPLICATION_JSON).content(body)
				.with(user(user)).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.result").value("VALID"));
			mvc.perform(post("/staff/scan").contentType(MediaType.APPLICATION_JSON)
				.content(body.replace(",\"scanId\":\"" + scanId + "\"", "")).with(user(user)).with(csrf()))
				.andExpect(status().isUnprocessableContent());
			mvc.perform(post("/staff/scan").contentType(MediaType.APPLICATION_JSON)
				.content(body.replace(scanId, "not-a-uuid")).with(user(user)).with(csrf()))
				.andExpect(status().is4xxClientError());
			mvc.perform(post("/staff/scan").contentType(MediaType.APPLICATION_JSON).content(body).with(user(user)))
				.andExpect(status().isForbidden());

			mvc.perform(get("/staff/scan").with(user(user)))
				.andExpect(content().string(containsString(
						"data-ticket-keys=\"MCowBQYDK2VwAyEAhpkj6frru+yOY63V2urEwtWyii7Byt59iPcLw1rs4I0=\"")))
				.andExpect(content().string(containsString("data-user=\"driver\"")));
		}

	}

	@Nested
	class OfflineList {

		@Autowired
		BookingProperties properties;

		StaffUser driverUser() {
			return (StaffUser) accounts.loadUserByUsername("driver");
		}

		@Test
		void aRunFromOhridListsItsTicketsWithoutNames() throws Exception {
			CreatedOrder ana = skopjeToday();
			CreatedOrder marko = support.issued("R1-0530", "SKP", bookable, today, student("Марко Марковски"));
			CreatedOrder iva = support.issued("R1-0530", "SKP", bookable, today, adult("Ива Ивановска", FareType.ONE_WAY));
			CreatedOrder elsewhere = support.issued("R1-1045", "SKP", bookable, today, adult("Лела Лазова", FareType.ONE_WAY));
			assertThat(scans.scan(token(marko), "R1-0530", today, driver).result()).isEqualTo(Outcome.VALID);
			jdbc.sql("UPDATE tickets SET status = 'VOID' WHERE order_id = ?").param(support.orderId(iva)).update();

			String body = mvc.perform(get("/staff/scan/list").param("run", "R1-0530").param("date", today.toString())
				.with(user(driverUser())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.listed").value(true))
				.andExpect(jsonPath("$.tickets.length()").value(3))
				.andExpect(jsonPath("$.tickets['" + OfflineLists.key(token(ana)) + "']").value("OPEN"))
				.andExpect(jsonPath("$.tickets['" + OfflineLists.key(token(marko)) + "']").value("USED"))
				.andExpect(jsonPath("$.tickets['" + OfflineLists.key(token(iva)) + "']").value("VOID"))
				.andExpect(jsonPath("$.tickets['" + OfflineLists.key(token(elsewhere)) + "']").doesNotExist())
				.andReturn().getResponse().getContentAsString();

			// Nothing that names a passenger or opens a ticket
			assertThat(body).doesNotContain("Ана", "Марко", "GL", token(ana).substring(3, 25), token(ana));
		}

		@Test
		void completeOnceSalesHaveClosedAndEveryPaidOrderHasItsTickets() throws Exception {
			CreatedOrder order = skopjeToday();
			boolean salesClosed = !clock.instant().isBefore(SkopjeTime.at(today, LocalTime.of(5, 30))
				.minus(properties.salesCutoff()).toInstant());

			mvc.perform(get("/staff/scan/list").param("run", "R1-0530").param("date", today.toString())
				.with(user(driverUser())))
				.andExpect(jsonPath("$.complete").value(salesClosed));

			// A paid order the office is still checking may yet get tickets on this departure
			jdbc.sql("UPDATE orders SET status = 'PAID' WHERE id = ?").param(support.orderId(order)).update();
			mvc.perform(get("/staff/scan/list").param("run", "R1-0530").param("date", today.toString())
				.with(user(driverUser())))
				.andExpect(jsonPath("$.complete").value(false));
		}

		@Test
		void aRunBackToOhridHasNoList() throws Exception {
			skopjeToday();
			mvc.perform(get("/staff/scan/list").param("run", "R2-0800").param("date", today.toString())
				.with(user(driverUser())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.listed").value(false))
				.andExpect(jsonPath("$.tickets").isEmpty());
		}

		@Test
		void onlyForDeparturesThatCanBeScannedAndOnlyForStaff() throws Exception {
			mvc.perform(get("/staff/scan/list").param("run", "R1-0530").param("date", today.minusDays(1).toString())
				.with(user(driverUser())))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.error").value("DATE_NOT_ALLOWED"));
			mvc.perform(get("/staff/scan/list").param("run", "R99-0000").param("date", today.toString())
				.with(user(driverUser())))
				.andExpect(jsonPath("$.error").value("UNKNOWN_RUN"));
			mvc.perform(get("/staff/scan/list").param("run", "R1-0530").param("date", today.toString()))
				.andExpect(status().is3xxRedirection());
		}

	}

}
