package mk.galeb.booking.staff.scan;

import static mk.galeb.booking.StaffTestSupport.adult;
import static mk.galeb.booking.StaffTestSupport.student;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.LocalDate;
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
import mk.galeb.booking.order.CreatedOrder;
import mk.galeb.booking.order.OrderService;
import mk.galeb.booking.payment.FakeGateway;
import mk.galeb.booking.staff.StaffAccounts;
import mk.galeb.booking.staff.StaffRole;
import mk.galeb.booking.staff.scan.ScanResult.Outcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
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

}
