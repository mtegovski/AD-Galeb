package mk.galeb.booking.staff.admin;

import static mk.galeb.booking.StaffTestSupport.adult;
import static mk.galeb.booking.StaffTestSupport.student;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;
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
import mk.galeb.booking.ticket.TicketIssuer;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * A cancelled departure from Ohrid: sales stay closed, late payments get no tickets, each paid
 * passenger is told once, and the ticket office refunds or rebooks.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({ TestcontainersConfiguration.class, PaidEventsRecorder.class, CapturedMail.class })
@Testcontainers(disabledWithoutDocker = true)
class CancellationTests {

	private static final String RUN = "R1-0530";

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
	QuotaService quota;

	@Autowired
	TicketIssuer issuer;

	@Autowired
	DailyReport dailyReport;

	@Autowired
	CapturedMail.Outbox outbox;

	@Autowired
	Clock clock;

	StaffTestSupport support;

	StaffUser admin;

	LocalDate bookable;

	@BeforeEach
	void setUp() {
		TestDatabase.clean(jdbc);
		outbox.clear();
		support = new StaffTestSupport(orderService, fakeGateway, mvc, jdbc, accounts);
		admin = support.staff("office", StaffRole.ADMIN);
		bookable = SkopjeTime.today(clock).plusDays(7);
	}

	@Test
	void aPaymentWithinTheHoldOfACancelledDepartureGetsNoTickets() throws Exception {
		CreatedOrder order = pending("late@example.com", SiteLocale.MK);
		cancel().andExpect(flash().attributeExists("notice"));

		pay(order);

		assertThat(statusOf(order)).isEqualTo("NEEDS_REVIEW");
		assertThat(reviewReason(order)).isEqualTo("Paid for a departure the office cancelled");
		assertThat(support.ticketNumbers(order)).isEmpty();
		assertThat(outbox.to("late@example.com")).isEmpty();
		mvc.perform(get("/orders/{id}", order.orderId()))
			.andExpect(jsonPath("$.status").value("NEEDS_REVIEW"))
			.andExpect(jsonPath("$.departureCancelled").value(true));

		// Paid, without tickets: still told, like everyone who paid
		notifyPassengers().andExpect(flash().attribute("notice", "Е-поштата за откажувањето се испраќа до 1 нарачка."));
		MimeMessage told = outbox.awaitTo("late@example.com", 1).getFirst();
		assertThat(told.getSubject()).startsWith("Откажано поаѓање:");
		assertThat(text(told)).contains(gatewayId(order), "+389 46 260 339");
		Awaitility.await().until(() -> sentCancellationEmails() == 1);
	}

	@Test
	void aPaidOrderNotYetIssuedWhenTheDepartureIsCancelledGoesToReview() throws Exception {
		CreatedOrder order = pending("between@example.com", SiteLocale.MK);
		jdbc.sql("UPDATE orders SET status = 'PAID', paid_at = ? WHERE public_id = ?")
			.params(LocalDateTime.now(clock.withZone(ZoneOffset.UTC)), order.orderId())
			.update();
		cancel();

		assertThat(issuer.issue(support.orderId(order))).isFalse();

		assertThat(statusOf(order)).isEqualTo("NEEDS_REVIEW");
		assertThat(reviewReason(order)).contains("cancelled before the tickets were issued");
		assertThat(support.ticketNumbers(order)).isEmpty();
	}

	@Test
	void eachPaidPassengerIsToldOnceInTheirLanguageWithoutTickets() throws Exception {
		CreatedOrder mk = issued();
		CreatedOrder en = issued();
		jdbc.sql("UPDATE orders SET locale = 'en' WHERE public_id = ?").param(en.orderId()).update();
		CreatedOrder unpaid = pending("unpaid@example.com", SiteLocale.SR);
		cancel();
		ticketEmailsSent();
		outbox.clear();

		notifyPassengers().andExpect(flash().attribute("notice", "Е-поштата за откажувањето се испраќа до 2 нарачки."));

		MimeMessage toMk = outbox.awaitTo(email(mk), 1).getFirst();
		MimeMessage toEn = outbox.awaitTo(email(en), 1).getFirst();
		assertThat(toMk.getSubject()).startsWith("Откажано поаѓање: Охрид → Скопје");
		assertThat(toEn.getSubject()).startsWith("Departure cancelled: Ohrid → Skopje");
		String text = text(toEn);
		assertThat(text).contains("full refund", "ticket for another departure", "+389 46 260 339",
				gatewayId(en));
		assertThat(hasAttachment(toEn)).isFalse();
		assertThat(outbox.to("unpaid@example.com")).isEmpty();

		notifyPassengers().andExpect(flash().attribute("notice", "Нема нови патници за известување."));
		assertThat(cancellationEmails()).isEqualTo(2);
		Awaitility.await().until(() -> sentCancellationEmails() == 2);
		assertThat(outbox.to(email(mk))).hasSize(1);

		// The result page keeps the ticket email's status, and says the departure is cancelled
		mvc.perform(get("/orders/{id}", mk.orderId()))
			.andExpect(jsonPath("$.departureCancelled").value(true))
			.andExpect(jsonPath("$.emailStatus").value("SENT"));
		assertThat(statusOf(unpaid)).isEqualTo("PENDING");
	}

	@Test
	void aPaymentAfterThePassengersWereToldIsToldByItself() throws Exception {
		issued();
		CreatedOrder late = pending("after@example.com", SiteLocale.EN);
		cancel();
		notifyPassengers().andExpect(flash().attribute("notice", "Е-поштата за откажувањето се испраќа до 1 нарачка."));
		assertThat(outbox.to("after@example.com")).isEmpty();

		pay(late);

		assertThat(statusOf(late)).isEqualTo("NEEDS_REVIEW");
		MimeMessage told = outbox.awaitTo("after@example.com", 1).getFirst();
		assertThat(told.getSubject()).startsWith("Departure cancelled:");
		Awaitility.await().until(() -> sentCancellationEmails() == 2);
		notifyPassengers().andExpect(flash().attribute("notice", "Нема нови патници за известување."));
	}

	@Test
	void aPaymentBeforeThePassengersAreToldWaitsForTheOffice() throws Exception {
		CreatedOrder late = pending("before@example.com", SiteLocale.MK);
		cancel();
		pay(late);
		assertThat(cancellationEmails()).isZero();
	}

	@Test
	void aCancellationIsTakenBackOnlyBeforeAnyoneIsTold() throws Exception {
		issued();
		cancel();
		restore().andExpect(flash().attributeExists("notice"));
		QuotaService.DepartureSeats seats = quota.seats(RUN, bookable);
		assertThat(seats.cancelled()).isFalse();
		assertThat(seats.salesClosed()).as("sales stay closed until the office opens them").isTrue();

		cancel();
		cancel().andExpect(flash().attribute("error", "Поаѓањето е веќе откажано."));
		notifyPassengers();
		restore()
			.andExpect(flash().attribute("error", "Патниците се веќе известени за откажувањето, па не може да се врати."));
		assertThat(quota.seats(RUN, bookable).cancelled()).isTrue();
	}

	@Test
	void eachStepNeedsItsConfirmation() throws Exception {
		mvc.perform(post("/staff/departures/cancel").param("run", RUN).param("date", bookable.toString())
			.with(user(admin)).with(csrf()))
			.andExpect(flash().attributeExists("error"));
		assertThat(quota.seats(RUN, bookable).cancelled()).isFalse();
		mvc.perform(post("/staff/departures/cancel").param("run", RUN)
			.param("date", SkopjeTime.today(clock).minusDays(1).toString()).param("confirmed", "true")
			.with(user(admin)).with(csrf()))
			.andExpect(flash().attribute("error", "Поаѓањето е во минатото."));
		mvc.perform(post("/staff/departures/cancel").param("run", "R2-0800").param("date", bookable.toString())
			.param("confirmed", "true").with(user(admin)).with(csrf()))
			.andExpect(flash().attribute("error", "Нема такво поаѓање."));
	}

	@Test
	void theQuotaFormKeepsACancelledDepartureClosed() throws Exception {
		cancel();
		mvc.perform(post("/staff/quota").param("run", RUN).param("date", bookable.toString()).param("capacity", "20")
			.with(user(admin)).with(csrf()))
			.andExpect(flash().attributeExists("error"));
		assertThat(quota.seats(RUN, bookable).salesClosed()).isTrue();
		mvc.perform(get("/booking/options").param("run", RUN).param("to", "SKP").param("date", bookable.toString()))
			.andExpect(jsonPath("$.closedReason").value("SALES_CLOSED"));
	}

	@Test
	void theTicketOfficeRebooksAPaidOrderOfACancelledDeparture() throws Exception {
		CreatedOrder order = issued();
		String path = "/staff/orders/" + order.orderId() + "/rebook";
		mvc.perform(post(path).param("note", "Шалтер 0412, 21.12. во 05:30").with(user(admin)).with(csrf()))
			.andExpect(flash().attribute("error", "Поаѓањето не е откажано."));

		cancel();
		String page = page("/staff/orders/" + order.orderId());
		assertThat(page).contains("Поаѓањето е откажано.", "Пребукирано на шалтер…")
			.doesNotContain("Испрати ги билетите повторно");

		mvc.perform(post(path).param("note", "  ").with(user(admin)).with(csrf()))
			.andExpect(flash().attribute("error", "Впишете што доби патникот на шалтерот (до 500 знаци)."));
		mvc.perform(post(path).param("note", "Шалтер 0412, 21.12. во 05:30").with(user(admin)).with(csrf()))
			.andExpect(flash().attributeExists("notice"));

		assertThat(statusOf(order)).isEqualTo("REBOOKED");
		assertThat(jdbc.sql("SELECT COUNT(*) FROM tickets WHERE order_id = ? AND status = 'VALID'")
			.param(support.orderId(order)).query(Integer.class).single()).isZero();
		assertThat(jdbc.sql("SELECT payload FROM payment_events WHERE order_id = ? AND kind = 'rebooked'")
			.param(support.orderId(order)).query(String.class).single()).contains("office", "Шалтер 0412");
		mvc.perform(get("/orders/{id}", order.orderId())).andExpect(jsonPath("$.status").value("REBOOKED"));
		mvc.perform(post(path).param("note", "again").with(user(admin)).with(csrf()))
			.andExpect(flash().attributeExists("error"));
	}

	@Test
	void anOrderHeldForReviewIsNotIssuedOnACancelledDeparture() throws Exception {
		CreatedOrder order = pending("review@example.com", SiteLocale.MK);
		cancel();
		pay(order);

		mvc.perform(post("/staff/orders/" + order.orderId() + "/issue").with(user(admin)).with(csrf()))
			.andExpect(flash().attributeExists("error"));
		assertThat(statusOf(order)).isEqualTo("NEEDS_REVIEW");
		assertThat(page("/staff/orders/" + order.orderId())).doesNotContain("Издај и испрати билети");

		mvc.perform(post("/staff/orders/" + order.orderId() + "/refund").param("confirmed", "true")
			.with(user(admin)).with(csrf()))
			.andExpect(flash().attributeExists("notice"));
		assertThat(statusOf(order)).isEqualTo("REFUNDED");
	}

	@Test
	void theDeparturesPageAndTheMorningReportShowWhatIsLeft() throws Exception {
		issued();
		issued();
		cancel();

		String page = page("/staff/departures?date=" + bookable);
		assertThat(page).contains("ОТКАЖАНО", "Извести ги патниците (2)", "Врати го поаѓањето");

		notifyPassengers();
		page = page("/staff/departures?date=" + bookable);
		assertThat(page).doesNotContain("Извести ги патниците (", "Врати го поаѓањето");

		assertThat(dailyReport.text(SkopjeTime.today(clock)))
			.contains("Cancelled departures with paid orders still to settle:", RUN + " " + bookable + ": 2 to refund or rebook");
	}

	// --- helpers ---

	CreatedOrder pending(String email, SiteLocale locale) {
		return orderService.create(new CreateOrderRequest(RUN, "SKP", bookable, locale, email, "+38970123456",
				List.of(adult("Ана Петровска", FareType.ONE_WAY)), true, null), "127.0.0.1");
	}

	CreatedOrder issued() throws Exception {
		return support.issued(RUN, "SKP", bookable, bookable, adult("Ана Петровска", FareType.RETURN),
				student("Марко Марковски"));
	}

	void pay(CreatedOrder order) throws Exception {
		MockHttpServletRequestBuilder request = post("/payments/return").contentType(MediaType.APPLICATION_FORM_URLENCODED);
		fakeGateway.signedResult(order.gateway().fields().get("orderId"), Long.toString(order.amountMkd() * 100L), "807", true)
			.forEach(request::param);
		mvc.perform(request).andExpect(status().isSeeOther());
	}

	ResultActions cancel() throws Exception {
		return mvc.perform(post("/staff/departures/cancel").param("run", RUN).param("date", bookable.toString())
			.param("confirmed", "true").with(user(admin)).with(csrf()));
	}

	ResultActions notifyPassengers() throws Exception {
		return mvc.perform(post("/staff/departures/notify").param("run", RUN).param("date", bookable.toString())
			.param("confirmed", "true").with(user(admin)).with(csrf()));
	}

	ResultActions restore() throws Exception {
		return mvc.perform(post("/staff/departures/restore")
			.param("run", RUN).param("date", bookable.toString()).with(user(admin)).with(csrf()));
	}

	String page(String path) throws Exception {
		return mvc.perform(get(path).with(user(admin)))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	String statusOf(CreatedOrder order) {
		return jdbc.sql("SELECT status FROM orders WHERE public_id = ?").param(order.orderId()).query(String.class).single();
	}

	String reviewReason(CreatedOrder order) {
		return jdbc.sql("SELECT review_reason FROM orders WHERE public_id = ?").param(order.orderId()).query(String.class).single();
	}

	String email(CreatedOrder order) {
		return jdbc.sql("SELECT email FROM orders WHERE public_id = ?").param(order.orderId()).query(String.class).single();
	}

	String gatewayId(CreatedOrder order) {
		return order.gateway().fields().get("orderId");
	}

	/** Ticket emails go out in the background: waits until none is left to send */
	void ticketEmailsSent() {
		Awaitility.await().until(() -> jdbc.sql("SELECT COUNT(*) FROM email_log WHERE kind = 'tickets' AND status <> 'SENT'")
			.query(Integer.class).single() == 0);
	}

	int cancellationEmails() {
		return jdbc.sql("SELECT COUNT(*) FROM email_log WHERE kind = 'cancellation'").query(Integer.class).single();
	}

	int sentCancellationEmails() {
		return jdbc.sql("SELECT COUNT(*) FROM email_log WHERE kind = 'cancellation' AND status = 'SENT'")
			.query(Integer.class).single();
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

	static boolean hasAttachment(Part part) throws Exception {
		if (part.isMimeType("multipart/*")) {
			Multipart multipart = (Multipart) part.getContent();
			for (int i = 0; i < multipart.getCount(); i++) {
				if (hasAttachment(multipart.getBodyPart(i))) {
					return true;
				}
			}
			return false;
		}
		return Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition()) || part.isMimeType("image/*");
	}

}
