package mk.galeb.booking.order;

import static mk.galeb.booking.StaffTestSupport.adult;
import static mk.galeb.booking.StaffTestSupport.student;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;
import mk.galeb.booking.CapturedMail;
import mk.galeb.booking.PaidEventsRecorder;
import mk.galeb.booking.StaffTestSupport;
import mk.galeb.booking.TestDatabase;
import mk.galeb.booking.TestcontainersConfiguration;
import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.LockingTransactions;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.config.BookingProperties;
import mk.galeb.booking.payment.FakeGateway;
import mk.galeb.booking.quota.QuotaService;
import mk.galeb.booking.staff.StaffAccounts;
import mk.galeb.booking.staff.StaffRole;
import mk.galeb.booking.staff.admin.DailyReport;
import mk.galeb.booking.staff.scan.ScanResult.Outcome;
import mk.galeb.booking.staff.scan.ScanService;
import mk.galeb.booking.ticket.EmailLog;
import mk.galeb.booking.ticket.TicketMailer;
import mk.galeb.booking.ticket.TicketRepository;
import org.awaitility.Awaitility;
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
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * A passenger cancelling their booking online (docs/online-booking.md §8): before the deadline and
 * before any ticket is used; the tickets void and seats free at once, and the office refunds the
 * price less the fee. On in the test settings: 24 hours before the departure from Ohrid, 10% fee.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({ TestcontainersConfiguration.class, PaidEventsRecorder.class, CapturedMail.class })
@Testcontainers(disabledWithoutDocker = true)
class SelfCancellationTests {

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
	SelfCancellation cancellations;

	@Autowired
	OrderRepository orders;

	@Autowired
	TicketRepository tickets;

	@Autowired
	QuotaService quota;

	@Autowired
	EmailLog emails;

	@Autowired
	TicketMailer mailer;

	@Autowired
	LockingTransactions transactions;

	@Autowired
	OrderAdmin orderAdmin;

	@Autowired
	ScanService scans;

	@Autowired
	DailyReport dailyReport;

	@Autowired
	CapturedMail.Outbox outbox;

	@Autowired
	Clock clock;

	StaffTestSupport support;

	LocalDate today;

	LocalDate bookable;

	int driver;

	@BeforeEach
	void setUp() {
		TestDatabase.clean(jdbc);
		outbox.clear();
		support = new StaffTestSupport(orderService, fakeGateway, mvc, jdbc, accounts);
		today = SkopjeTime.today(clock);
		bookable = today.plusDays(7);
		driver = support.staff("driver", StaffRole.DRIVER).id();
	}

	/** Two passengers on R1-0530 next week: 1350 MKD (adult return) and a student return */
	CreatedOrder booked() throws Exception {
		return support.issued("R1-0530", "SKP", bookable, bookable, adult("Ана Петровска", FareType.RETURN),
				student("Марко Марковски"));
	}

	ResultActions cancel(CreatedOrder order) throws Exception {
		return mvc.perform(post("/orders/{id}/cancel", order.orderId()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"confirmed\":true}"));
	}

	String statusOf(CreatedOrder order) {
		return jdbc.sql("SELECT status FROM orders WHERE public_id = ?").param(order.orderId()).query(String.class).single();
	}

	String emailOf(CreatedOrder order) {
		return jdbc.sql("SELECT email FROM orders WHERE public_id = ?").param(order.orderId()).query(String.class).single();
	}

	static String gatewayId(CreatedOrder order) {
		return order.gateway().fields().get("orderId");
	}

	int amountOf(CreatedOrder order) {
		return jdbc.sql("SELECT amount_mkd FROM orders WHERE public_id = ?").param(order.orderId())
			.query(Integer.class).single();
	}

	List<String> ticketStatuses(CreatedOrder order) {
		return jdbc.sql("SELECT t.status FROM tickets t JOIN orders o ON o.id = t.order_id WHERE o.public_id = ?")
			.param(order.orderId()).query(String.class).list();
	}

	int seatsTaken() {
		return quota.seats("R1-0530", bookable).taken();
	}

	/** The confirmation emails sent to the order's buyer (the tickets email aside) */
	List<MimeMessage> confirmations(CreatedOrder order) throws Exception {
		List<MimeMessage> found = new ArrayList<>();
		for (MimeMessage message : outbox.to(emailOf(order))) {
			if (message.getSubject().startsWith("Откажана резервација")) {
				found.add(message);
			}
		}
		return found;
	}

	@Test
	void cancelledBeforeTheDeadlineVoidsTheTicketsFreesTheSeatsAndLeavesTheRefundToTheOffice() throws Exception {
		CreatedOrder order = booked();
		int amount = amountOf(order);
		int fee = Math.round(amount * 0.10f);
		assertThat(seatsTaken()).isEqualTo(2);
		mvc.perform(get("/orders/{id}", order.orderId()))
			.andExpect(jsonPath("$.cancellation.open").value(true))
			.andExpect(jsonPath("$.cancellation.refundMkd").value(amount - fee))
			.andExpect(jsonPath("$.cancellation.feeMkd").value(fee))
			.andExpect(jsonPath("$.cancellation.until").value(SkopjeTime.at(bookable, LocalTime.of(5, 30))
				.minusHours(24).toInstant().toString()));

		cancel(order).andExpect(status().isNoContent());

		assertThat(statusOf(order)).isEqualTo("REFUND_DUE");
		assertThat(ticketStatuses(order)).containsOnly("VOID").hasSize(2);
		assertThat(seatsTaken()).isZero();
		mvc.perform(get("/orders/{id}", order.orderId()))
			.andExpect(jsonPath("$.status").value("REFUND_DUE"))
			.andExpect(jsonPath("$.refundMkd").value(amount - fee))
			.andExpect(jsonPath("$.cancellation").doesNotExist())
			.andExpect(jsonPath("$.tickets").doesNotExist());
		Awaitility.await().until(() -> confirmations(order).size() == 1);
		String text = text(confirmations(order).getFirst());
		assertThat(text).contains(gatewayId(order), String.format("%,d", amount - fee).replace(',', '.'),
				"+389 46 260 339");
		assertThat(dailyReport.send(today.plusDays(1)))
			.contains("Cancelled by the passenger online, refund still to make in the bank portal: 1",
					gatewayId(order) + " (R1-0530 " + bookable + "): " + (amount - fee) + " MKD, cancelled " + today);

		// Cancelling again changes nothing and sends nothing
		cancel(order).andExpect(status().isNoContent());
		assertThat(jdbc.sql("SELECT COUNT(*) FROM payment_events WHERE kind = 'passenger_cancelled'")
			.query(Integer.class).single()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT COUNT(*) FROM email_log WHERE kind = 'cancel_confirm'")
			.query(Integer.class).single()).isEqualTo(1);

		// The office refunds it in the bank's portal and marks it
		orderAdmin.refund(order.orderId(), "office");
		assertThat(statusOf(order)).isEqualTo("REFUNDED");
		assertThat(dailyReport.send(today.plusDays(1))).doesNotContain("refund still to make")
			// What went back to the card, not the price paid
			.contains("Marked refunded: 1 orders, " + (amount - fee) + " MKD");
	}

	@Test
	void theDriverCanNoLongerBoardIt() throws Exception {
		CreatedOrder order = support.issued("R1-0530", "SKP", bookable, today, adult("Ана Петровска", FareType.ONE_WAY));
		support.moveTo(order, bookable, bookable);
		cancel(order).andExpect(status().isNoContent());
		support.moveTo(order, today, today);

		assertThat(scans.scan(support.tokens(order).getFirst(), "R1-0530", today, driver).result())
			.isEqualTo(Outcome.VOID);
	}

	@Test
	void onlyBeforeTheDeadline() throws Exception {
		CreatedOrder order = booked();
		// Today's 05:30 is less than 24 hours away, or past
		support.moveTo(order, today, today.plusDays(30));

		mvc.perform(get("/orders/{id}", order.orderId()))
			.andExpect(jsonPath("$.cancellation.open").value(false));
		cancel(order).andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("CANCEL_DEADLINE_PASSED"));
		assertThat(statusOf(order)).isEqualTo("ISSUED");
		assertThat(ticketStatuses(order)).containsOnly("VALID");
	}

	@Test
	void theDeadlineIsTheDepartureFromOhridLessTheSetTimeInSkopje() throws Exception {
		CreatedOrder order = booked();
		OrderRepository.OrderRow row = orders.findByPublicId(order.orderId()).orElseThrow();
		Instant deadline = SkopjeTime.at(bookable, LocalTime.of(5, 30)).minusHours(24).toInstant();

		assertThat(at(deadline.minusSeconds(1)).offer(row, false).open()).isTrue();
		assertThat(at(deadline).offer(row, false).open()).isFalse();
		assertThatThrownBy(() -> at(deadline).cancel(order.orderId()))
			.hasFieldOrPropertyWithValue("code", "CANCEL_DEADLINE_PASSED");
		at(deadline.minusSeconds(1)).cancel(order.orderId());
		assertThat(statusOf(order)).isEqualTo("REFUND_DUE");
	}

	SelfCancellation at(Instant now) {
		return new SelfCancellation(new BookingProperties.SelfCancel(true, Duration.ofHours(24), 10), orders, tickets,
				quota, emails, mailer, transactions, Clock.fixed(now, ZoneOffset.UTC));
	}

	@Test
	void notOnceATicketWasUsed() throws Exception {
		// Bought last week: the outbound part used on R1-0530 today, the return still open
		CreatedOrder order = support.issued("R1-0530", "SKP", bookable, today, adult("Ана Петровска", FareType.RETURN));
		assertThat(scans.scan(support.tokens(order).getFirst(), "R1-0530", today, driver).result())
			.isEqualTo(Outcome.VALID);
		support.moveTo(order, bookable, bookable.plusDays(30));

		mvc.perform(get("/orders/{id}", order.orderId())).andExpect(jsonPath("$.cancellation").doesNotExist());
		cancel(order).andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("TICKET_USED"));
		assertThat(statusOf(order)).isEqualTo("ISSUED");
	}

	@Test
	void notForADepartureTheOfficeCancelled() throws Exception {
		CreatedOrder order = booked();
		transactions.run("test", () -> {
			quota.lockCancelled("R1-0530", bookable);
			quota.markCancelled("R1-0530", bookable, "office");
			return null;
		});

		mvc.perform(get("/orders/{id}", order.orderId())).andExpect(jsonPath("$.cancellation").doesNotExist());
		cancel(order).andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("DEPARTURE_CANCELLED"));
		assertThat(statusOf(order)).isEqualTo("ISSUED");
	}

	@Test
	void onlyWhenConfirmedAndOnlyForAnOrderWithTickets() throws Exception {
		CreatedOrder order = booked();
		mvc.perform(post("/orders/{id}/cancel", order.orderId()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"confirmed\":false}")).andExpect(status().is4xxClientError());
		assertThat(statusOf(order)).isEqualTo("ISSUED");

		mvc.perform(post("/orders/{id}/cancel", "no-such-order").contentType(MediaType.APPLICATION_JSON)
			.content("{\"confirmed\":true}")).andExpect(status().isNotFound());

		jdbc.sql("UPDATE orders SET status = 'NEEDS_REVIEW' WHERE public_id = ?").param(order.orderId()).update();
		cancel(order).andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("WRONG_STATUS"));
	}

	@Test
	void offOnlyTheOfficeCancels() throws Exception {
		CreatedOrder order = booked();
		SelfCancellation off = new SelfCancellation(new BookingProperties.SelfCancel(false, Duration.ofHours(24), 10),
				orders, tickets, quota, emails, mailer, transactions, clock);

		assertThat(off.offer(orders.findByPublicId(order.orderId()).orElseThrow(), false)).isNull();
		assertThatThrownBy(() -> off.cancel(order.orderId())).isInstanceOf(BookingException.class)
			.hasFieldOrPropertyWithValue("code", "CANCEL_NOT_OFFERED");
		assertThat(statusOf(order)).isEqualTo("ISSUED");
	}

	@Test
	void theFeeIsRoundedToWholeDenars() {
		SelfCancellation tenPercent = at(clock.instant());
		assertThat(tenPercent.fee(1350)).isEqualTo(135);
		assertThat(tenPercent.fee(1355)).isEqualTo(136);
		assertThat(tenPercent.fee(1354)).isEqualTo(135);
		SelfCancellation free = new SelfCancellation(new BookingProperties.SelfCancel(true, Duration.ofHours(24), 0),
				orders, tickets, quota, emails, mailer, transactions, clock);
		assertThat(free.fee(1350)).isZero();
	}

	@Test
	void aScanAndACancellationAtOnceHaveOneWinner() throws Exception {
		for (int round = 0; round < 10; round++) {
			CreatedOrder order = support.issued("R1-0530", "SKP", bookable, today,
					adult("Ана Петровска " + round, FareType.ONE_WAY));
			// Cancellable (next week's deadline) and scannable (today) at the same time
			SelfCancellation open = at(SkopjeTime.at(today, LocalTime.of(5, 30)).minusDays(2).toInstant());
			String token = support.tokens(order).getFirst();
			CountDownLatch start = new CountDownLatch(1);
			Callable<Outcome> scan = () -> {
				start.await();
				return scans.scan(token, "R1-0530", today, driver).result();
			};
			Callable<String> cancel = () -> {
				start.await();
				try {
					open.cancel(order.orderId());
					return "CANCELLED";
				}
				catch (BookingException e) {
					return e.code();
				}
			};
			try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
				Future<Outcome> scanned = pool.submit(scan);
				Future<String> cancelled = pool.submit(cancel);
				start.countDown();
				List<Object> outcome = List.of(scanned.get(), cancelled.get());
				assertThat(outcome).isIn(List.of(Outcome.VALID, "TICKET_USED"), List.of(Outcome.VOID, "CANCELLED"));
				boolean used = jdbc.sql("""
						SELECT c.used_at IS NOT NULL FROM ticket_coupons c JOIN tickets t ON t.id = c.ticket_id
						 JOIN orders o ON o.id = t.order_id WHERE o.public_id = ?""")
					.param(order.orderId()).query(Boolean.class).single();
				assertThat(used).isEqualTo(outcome.getFirst() == Outcome.VALID);
				assertThat(statusOf(order)).isEqualTo(used ? "ISSUED" : "REFUND_DUE");
			}
		}
	}

	static String text(Part part) throws Exception {
		if (part.isMimeType("text/plain")) {
			return (String) part.getContent();
		}
		if (part.isMimeType("multipart/*")) {
			Multipart multipart = (Multipart) part.getContent();
			StringBuilder text = new StringBuilder();
			for (int i = 0; i < multipart.getCount(); i++) {
				text.append(text(multipart.getBodyPart(i)));
			}
			return text.toString();
		}
		return "";
	}

}
