package mk.galeb.booking.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;
import mk.galeb.booking.CapturedMail;
import mk.galeb.booking.PaidEventsRecorder;
import mk.galeb.booking.TestDatabase;
import mk.galeb.booking.TestcontainersConfiguration;
import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;
import mk.galeb.booking.common.SiteLocale;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.order.CreateOrderRequest;
import mk.galeb.booking.order.CreatedOrder;
import mk.galeb.booking.order.OrderService;
import mk.galeb.booking.payment.FakeGateway;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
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
 * Tickets after payment against a real MySQL (docs/online-booking.md §11–12): issuing, the email
 * with its QR codes and PDF, the ticket endpoints, resends, retries and catching up after a crash.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({ TestcontainersConfiguration.class, PaidEventsRecorder.class, CapturedMail.class })
@Testcontainers(disabledWithoutDocker = true)
class TicketFlowTests {

	static final String SITE = "https://galeb.mk";

	/** The test profile's booking.public-api-url */
	static final String API = "http://localhost:8080";

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	OrderService orderService;

	@Autowired
	FakeGateway fakeGateway;

	@Autowired
	TicketTokenSigner signer;

	@Autowired
	TicketIssuer issuer;

	@Autowired
	TicketDeliveryJob deliveryJob;

	@Autowired
	CapturedMail.Outbox outbox;

	@Autowired
	Clock clock;

	LocalDate travelDate;

	/** A new address per order, so a background send from one test can't be counted in another */
	static final AtomicInteger customers = new AtomicInteger();

	@BeforeEach
	void cleanDatabase() {
		TestDatabase.clean(jdbc);
		outbox.clear();
		travelDate = SkopjeTime.today(clock).plusDays(7);
	}

	/** An order in Macedonian for a new customer: Ана (adult, return) and Марко (student, return) */
	CreatedOrder order() {
		return orderService.create(new CreateOrderRequest("R1-0530", "SKP", travelDate, SiteLocale.MK,
				"customer" + customers.incrementAndGet() + "@example.com", "+38970123456",
				List.of(new CreateOrderRequest.Passenger("Ана Петровска", PassengerType.ADULT, FareType.RETURN),
						new CreateOrderRequest.Passenger("Марко Марковски", PassengerType.STUDENT, FareType.RETURN)),
				true, null), "127.0.0.1");
	}

	String email(CreatedOrder order) {
		return jdbc.sql("SELECT email FROM orders WHERE public_id = ?").param(order.orderId()).query(String.class).single();
	}

	long id(CreatedOrder order) {
		return jdbc.sql("SELECT id FROM orders WHERE public_id = ?").param(order.orderId()).query(Long.class).single();
	}

	String orderStatus(CreatedOrder order) {
		return jdbc.sql("SELECT status FROM orders WHERE public_id = ?").param(order.orderId()).query(String.class).single();
	}

	/** Pays the order through the bank return, as a customer would */
	CreatedOrder paid(CreatedOrder order) throws Exception {
		String gatewayId = order.gateway().fields().get("orderId");
		MockHttpServletRequestBuilder request = post("/payments/return").contentType(MediaType.APPLICATION_FORM_URLENCODED);
		fakeGateway.signedResult(gatewayId, Long.toString(order.amountMkd() * 100L), "807", true).forEach(request::param);
		mvc.perform(request).andExpect(status().isSeeOther());
		return order;
	}

	List<Map<String, Object>> tickets(CreatedOrder order) {
		return jdbc.sql("""
				SELECT t.* FROM tickets t JOIN orders o ON o.id = t.order_id WHERE o.public_id = ? ORDER BY t.id""")
			.param(order.orderId())
			.query()
			.listOfRows();
	}

	List<String> tokens(CreatedOrder order) {
		return tickets(order).stream().map(t -> (String) t.get("qr_token")).toList();
	}

	Map<String, Object> emailRow(CreatedOrder order) {
		return jdbc.sql("""
				SELECT e.* FROM email_log e JOIN orders o ON o.id = e.order_id WHERE o.public_id = ?
				 ORDER BY e.id DESC LIMIT 1""")
			.param(order.orderId())
			.query()
			.singleRow();
	}

	LocalDateTime now() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
	}

	void makeEmailsDue() {
		jdbc.sql("UPDATE email_log SET next_attempt_at = ? WHERE status = 'QUEUED'").param(now().minusSeconds(1)).update();
	}

	@Nested
	class Issuing {

		@Test
		void paymentIssuesATicketPerPassengerWithItsCoupons() throws Exception {
			CreatedOrder order = paid(order());

			assertThat(orderStatus(order)).isEqualTo("ISSUED");
			List<Map<String, Object>> tickets = tickets(order);
			assertThat(tickets).hasSize(2);
			assertThat(tickets).extracting(t -> t.get("passenger_name")).containsExactly("Ана Петровска", "Марко Марковски");
			assertThat(tickets).extracting(t -> t.get("price_mkd")).containsExactly(1350L, 950L);
			for (Map<String, Object> ticket : tickets) {
				assertThat((String) ticket.get("ticket_no")).matches("GL[2-9A-HJKMNP-Z]{8}");
				assertThat(signer.isGenuine((String) ticket.get("qr_token"))).isTrue();
				assertThat(ticket).containsEntry("status", "VALID");
			}

			List<Map<String, Object>> coupons = jdbc.sql("""
					SELECT c.* FROM ticket_coupons c WHERE c.ticket_id = ? ORDER BY c.leg""")
				.param(tickets.get(0).get("id"))
				.query()
				.listOfRows();
			assertThat(coupons).hasSize(2);
			assertThat(coupons.get(0)).containsEntry("leg", "outbound")
				.containsEntry("run_id", "R1-0530")
				.containsEntry("travel_date", java.sql.Date.valueOf(travelDate))
				.containsEntry("valid_until", java.sql.Date.valueOf(travelDate));
			assertThat(coupons.get(1)).containsEntry("leg", "return")
				.containsEntry("run_id", null)
				.containsEntry("valid_from", java.sql.Date.valueOf(travelDate))
				.containsEntry("valid_until", java.sql.Date.valueOf(travelDate.plusDays(30)));
		}

		@Test
		void aOneWayTicketHasOnlyItsOutboundCoupon() throws Exception {
			CreatedOrder order = paid(orderService.create(new CreateOrderRequest("R1-0530", "SKP", travelDate,
					SiteLocale.EN, "oneway@example.com", "+38970123456",
					List.of(new CreateOrderRequest.Passenger("Ana", PassengerType.ADULT, FareType.ONE_WAY)), true, null),
					"127.0.0.1"));

			assertThat(jdbc.sql("""
					SELECT c.leg FROM ticket_coupons c JOIN tickets t ON t.id = c.ticket_id JOIN orders o ON o.id = t.order_id
					 WHERE o.public_id = ?""").param(order.orderId()).query(String.class).list())
				.containsExactly("outbound");
		}

		@Test
		void issuingAgainChangesNothing() throws Exception {
			CreatedOrder order = paid(order());
			List<String> before = tokens(order);

			assertThat(issuer.issue(id(order))).isFalse();
			assertThat(deliveryJob.run().issued()).isZero();

			assertThat(tokens(order)).isEqualTo(before);
		}

		@Test
		void anUnpaidOrderGetsNoTickets() {
			CreatedOrder order = order();

			assertThat(issuer.issue(id(order))).isFalse();
			assertThat(tickets(order)).isEmpty();
			assertThat(orderStatus(order)).isEqualTo("PENDING");
		}

		/** The app stopped between the payment and the tickets */
		@Test
		void theDeliveryJobIssuesAPaidOrderLeftWithoutTickets() {
			CreatedOrder order = order();
			jdbc.sql("UPDATE orders SET status = 'PAID', paid_at = ? WHERE public_id = ?")
				.params(now().minusMinutes(5), order.orderId())
				.update();

			TicketDeliveryJob.Summary summary = deliveryJob.run();

			assertThat(summary.issued()).isEqualTo(1);
			assertThat(orderStatus(order)).isEqualTo("ISSUED");
			assertThat(tickets(order)).hasSize(2);
			assertThat(outbox.awaitTo(email(order), 1)).hasSize(1);
		}

		@Test
		void aJustPaidOrderIsLeftToTheIssuerAlreadyOnIt() {
			CreatedOrder order = order();
			jdbc.sql("UPDATE orders SET status = 'PAID', paid_at = ? WHERE public_id = ?")
				.params(now(), order.orderId())
				.update();

			assertThat(deliveryJob.run().issued()).isZero();
		}

		@Test
		void twoIssuersAtOnceMakeOneSetOfTickets() throws Exception {
			for (int round = 0; round < 5; round++) {
				CreatedOrder order = order();
				jdbc.sql("UPDATE orders SET status = 'PAID', paid_at = ? WHERE public_id = ?")
					.params(now(), order.orderId())
					.update();
				long orderId = id(order);
				CountDownLatch start = new CountDownLatch(1);
				try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
					Callable<Boolean> issue = () -> {
						start.await();
						return issuer.issue(orderId);
					};
					Future<Boolean> first = pool.submit(issue);
					Future<Boolean> second = pool.submit(issue);
					start.countDown();
					assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(true, false);
				}
				assertThat(tickets(order)).hasSize(2);
				assertThat(jdbc.sql("SELECT COUNT(*) FROM email_log WHERE order_id = ?").param(orderId)
					.query(Integer.class).single()).isEqualTo(1);
			}
		}

	}

	@Nested
	class Email {

		@Test
		void sendsTheTicketsInTheOrdersLanguage() throws Exception {
			CreatedOrder order = paid(order());

			MimeMessage message = outbox.awaitTo(email(order), 1).getFirst();

			assertThat(message.getSubject())
				.isEqualTo("Вашите билети: Охрид → Скопје, " + travelDate.format(TicketTexts.DATE) + ", 05:30");
			// Cyrillic headers are MIME-encoded, never raw UTF-8
			assertThat(message.getHeader("Subject")[0]).startsWith("=?UTF-8?");
			assertThat(message.getHeader("From")[0]).startsWith("=?UTF-8?").endsWith("<tickets@galeb.mk>");
			assertThat(message.getFrom()[0].toString()).contains("tickets@galeb.mk");

			Parts parts = Parts.of(message);
			assertThat(parts.text).contains("Ана Петровска", "Марко Марковски", "2.300 ден.",
					"Повратен, важи до " + travelDate.plusDays(30).format(TicketTexts.DATE),
					SITE + "/mk/book/result?order=" + order.orderId());
			assertThat(parts.html).contains("Ана Петровска", "Вашите билети", "lang=\"mk\"",
					API + "/orders/" + order.orderId() + "/tickets.pdf", SITE + "/mk/terms");
			for (Map<String, Object> ticket : tickets(order)) {
				String cid = "qr-" + ticket.get("ticket_no");
				assertThat(parts.html).contains("cid:" + cid);
				assertThat(QrDecoding.decode(parts.inline.get(cid))).isEqualTo(ticket.get("qr_token"));
			}
			assertThat(parts.attachments).containsOnlyKeys("galeb-tickets-" + order.gateway().fields().get("orderId") + ".pdf");

			assertThat(emailRow(order)).containsEntry("status", "SENT").containsEntry("attempts", 1);
		}

		@Test
		void theAttachedPdfHasAPagePerTicketInCyrillic() throws Exception {
			CreatedOrder order = paid(order());

			Parts parts = Parts.of(outbox.awaitTo(email(order), 1).getFirst());
			byte[] pdf = parts.attachments.values().iterator().next();

			try (PdfReader reader = new PdfReader(pdf)) {
				assertThat(reader.getNumberOfPages()).isEqualTo(2);
				PdfTextExtractor text = new PdfTextExtractor(reader);
				assertThat(text.getTextFromPage(1)).contains("Ана Петровска", "Охрид – Скопје");
				assertThat(text.getTextFromPage(2)).contains("Марко Марковски", "Студент");
			}
		}

		@Test
		void aFailedSendIsTriedAgainLater() throws Exception {
			CreatedOrder order = order();
			outbox.failFor(email(order), 1);
			paid(order);

			Awaitility.await().until(() -> emailRow(order).get("last_error") != null);
			Map<String, Object> row = emailRow(order);
			assertThat(row).containsEntry("status", "QUEUED").containsEntry("attempts", 1);
			assertThat(jdbc.sql("SELECT next_attempt_at FROM email_log WHERE id = ?").param(row.get("id"))
				.query(LocalDateTime.class).single()).isAfter(now().plusSeconds(50));
			assertThat(deliveryJob.run().emailed()).isZero(); // not due yet

			makeEmailsDue();
			assertThat(deliveryJob.run().emailed()).isEqualTo(1);

			assertThat(emailRow(order)).containsEntry("status", "SENT").containsEntry("attempts", 2);
			assertThat(outbox.to(email(order))).hasSize(1);
		}

		@Test
		void afterFiveFailuresTheOfficeIsAlerted() throws Exception {
			CreatedOrder order = order();
			outbox.failFor(email(order), 5);
			paid(order);
			Awaitility.await().until(() -> emailRow(order).get("last_error") != null);

			for (int attempt = 2; attempt <= 5; attempt++) {
				makeEmailsDue();
				deliveryJob.run();
			}

			assertThat(emailRow(order)).containsEntry("status", "FAILED").containsEntry("attempts", 5);
			makeEmailsDue();
			assertThat(deliveryJob.run().emailed()).isZero();
			// One address failing five times is the order's problem, not a failing mail server: one alert
			MimeMessage alert = outbox.awaitTo("info@galeb.mk", 1).getFirst();
			assertThat(alert.getSubject()).contains(order.orderId(), "not emailed");
			assertThat(outbox.to("info@galeb.mk")).hasSize(1);
			mvc.perform(get("/orders/" + order.orderId())).andExpect(jsonPath("$.emailStatus").value("FAILED"));
		}

	}

	@Nested
	class Endpoints {

		@Test
		void theOrderShowsItsTicketsOnceIssued() throws Exception {
			CreatedOrder order = paid(order());
			outbox.awaitTo(email(order), 1);
			List<String> tokens = tokens(order);

			mvc.perform(get("/orders/" + order.orderId()))
				.andExpect(jsonPath("$.status").value("ISSUED"))
				.andExpect(jsonPath("$.emailStatus").value("SENT"))
				.andExpect(jsonPath("$.pdfUrl").value(API + "/orders/" + order.orderId() + "/tickets.pdf"))
				.andExpect(jsonPath("$.tickets.length()").value(2))
				.andExpect(jsonPath("$.tickets[0].name").value("Ана Петровска"))
				.andExpect(jsonPath("$.tickets[0].type").value("adult"))
				.andExpect(jsonPath("$.tickets[0].fare").value("return"))
				.andExpect(jsonPath("$.tickets[0].returnValidUntil").value(travelDate.plusDays(30).toString()))
				.andExpect(jsonPath("$.tickets[0].qrUrl").value(API + "/tickets/" + tokens.get(0) + "/qr.png"))
				.andExpect(jsonPath("$.tickets[0].viewUrl").value(SITE + "/mk/ticket?t=" + tokens.get(0)));
		}

		@Test
		void aTicketCanBeSeenWithItsToken() throws Exception {
			CreatedOrder order = paid(order());
			String token = tokens(order).getFirst();

			mvc.perform(get("/tickets/" + token))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.name").value("Ана Петровска"))
				.andExpect(jsonPath("$.status").value("VALID"))
				.andExpect(jsonPath("$.run").value("R1-0530"))
				.andExpect(jsonPath("$.from").value("OHR"))
				.andExpect(jsonPath("$.to").value("SKP"))
				.andExpect(jsonPath("$.toName").value("Скопје"))
				.andExpect(jsonPath("$.departureTime").value("05:30"))
				.andExpect(jsonPath("$.arrivalTime").value("08:30"))
				.andExpect(jsonPath("$.locale").value("mk"))
				.andExpect(jsonPath("$.qrUrl").value(API + "/tickets/" + token + "/qr.png"));

			byte[] png = mvc.perform(get("/tickets/" + token + "/qr.png"))
				.andExpect(status().isOk())
				.andExpect(header().string("Content-Type", "image/png"))
				.andExpect(header().string("Cache-Control", "max-age=86400, private"))
				.andReturn()
				.getResponse()
				.getContentAsByteArray();
			assertThat(QrDecoding.decode(png)).isEqualTo(token);
		}

		@Test
		void forgedAndUnknownTokensAreNotFound() throws Exception {
			String token = tokens(paid(order())).getFirst();
			String forged = token.substring(0, 10) + (token.charAt(10) == 'A' ? 'B' : 'A') + token.substring(11);

			for (String wrong : List.of(forged, signer.newToken(), "nonsense")) {
				mvc.perform(get("/tickets/" + wrong))
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.error").value("TICKET_NOT_FOUND"));
				mvc.perform(get("/tickets/" + wrong + "/qr.png")).andExpect(status().isNotFound());
			}
		}

		@Test
		void thePdfIsThereOnceIssued() throws Exception {
			CreatedOrder pending = order();
			mvc.perform(get("/orders/" + pending.orderId() + "/tickets.pdf"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.error").value("NOT_ISSUED"));
			mvc.perform(get("/orders/AAAAAAAAAAAAAAAAAAAAAA/tickets.pdf")).andExpect(status().isNotFound());

			CreatedOrder order = paid(order());
			byte[] pdf = mvc.perform(get("/orders/" + order.orderId() + "/tickets.pdf"))
				.andExpect(status().isOk())
				.andExpect(header().string("Content-Type", "application/pdf"))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andReturn()
				.getResponse()
				.getContentAsByteArray();
			assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
			try (PdfReader reader = new PdfReader(pdf)) {
				assertThat(reader.getNumberOfPages()).isEqualTo(2);
			}
		}

		/** The longest name allowed still fits each ticket on its own page */
		@Test
		void aTicketWithTheLongestNameStaysOnOnePage() throws Exception {
			String longName = "Александра-Магдалена Петровска-Стојановска ".repeat(3).substring(0, 120);
			CreatedOrder order = paid(orderService.create(new CreateOrderRequest("R1-0530", "SKP", travelDate,
					SiteLocale.SR, "long-name@example.com", "+38970123456",
					List.of(new CreateOrderRequest.Passenger(longName, PassengerType.STUDENT, FareType.RETURN),
							new CreateOrderRequest.Passenger(longName, PassengerType.ADULT, FareType.RETURN)),
					true, null), "127.0.0.1"));

			byte[] pdf = mvc.perform(get("/orders/" + order.orderId() + "/tickets.pdf"))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsByteArray();
			try (PdfReader reader = new PdfReader(pdf)) {
				assertThat(reader.getNumberOfPages()).isEqualTo(2);
			}
		}

		@Test
		void theTicketsCanBeSentAgainThreeTimesAnHour() throws Exception {
			CreatedOrder order = paid(order());

			for (int i = 0; i < 3; i++) {
				mvc.perform(post("/orders/" + order.orderId() + "/resend")).andExpect(status().isAccepted());
			}
			mvc.perform(post("/orders/" + order.orderId() + "/resend"))
				.andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.error").value("RESEND_LIMIT"));
			assertThat(outbox.awaitTo(email(order), 4)).hasSize(4);

			// An hour later it's allowed again
			jdbc.sql("UPDATE email_log SET created_at = ? WHERE kind = 'resend'").param(now().minusMinutes(61)).update();
			mvc.perform(post("/orders/" + order.orderId() + "/resend")).andExpect(status().isAccepted());
		}

		@Test
		void onlyIssuedOrdersCanBeSentAgain() throws Exception {
			mvc.perform(post("/orders/" + order().orderId() + "/resend"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.error").value("NOT_ISSUED"));
			mvc.perform(post("/orders/AAAAAAAAAAAAAAAAAAAAAA/resend"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error").value("ORDER_NOT_FOUND"));
		}

	}

	/** The parts of a captured email: texts, inline images by Content-ID, attachments by name */
	static final class Parts {

		String text = "";

		String html = "";

		final Map<String, byte[]> inline = new LinkedHashMap<>();

		final Map<String, byte[]> attachments = new LinkedHashMap<>();

		static Parts of(MimeMessage message) throws Exception {
			Parts parts = new Parts();
			parts.walk(message);
			return parts;
		}

		private void walk(Part part) throws Exception {
			if (part.isMimeType("multipart/*")) {
				Multipart multipart = (Multipart) part.getContent();
				for (int i = 0; i < multipart.getCount(); i++) {
					walk(multipart.getBodyPart(i));
				}
			}
			else if (Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition())) {
				attachments.put(part.getFileName(), bytes(part));
			}
			else if (part instanceof BodyPart body && body.getHeader("Content-ID") != null) {
				inline.put(body.getHeader("Content-ID")[0].replaceAll("[<>]", ""), bytes(part));
			}
			else if (part.isMimeType("text/plain")) {
				text += part.getContent();
			}
			else if (part.isMimeType("text/html")) {
				html += part.getContent();
			}
		}

		private static byte[] bytes(Part part) throws Exception {
			try (InputStream in = part.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
				in.transferTo(out);
				return out.toByteArray();
			}
			catch (IOException e) {
				throw new IllegalStateException(e);
			}
		}

	}

}
