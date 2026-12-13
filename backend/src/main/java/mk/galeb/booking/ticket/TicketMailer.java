package mk.galeb.booking.ticket;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.annotation.PreDestroy;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import mk.galeb.booking.common.OfficeAlerts;
import mk.galeb.booking.config.BookingProperties;
import mk.galeb.booking.order.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/**
 * Sends the ticket email: HTML and plain text in the order's language, a QR image per ticket
 * (inline, {@code cid:}) and the PDF attached. Each email is a row in {@link EmailLog}; a failed
 * send is tried again later, up to {@value #MAX_ATTEMPTS} times, then the office is alerted.
 */
@Component
public class TicketMailer {

	private static final Logger log = LoggerFactory.getLogger(TicketMailer.class);

	static final int MAX_ATTEMPTS = 5;

	/** Different emails failing in a row after which the office hears the mail server is failing */
	static final int FAILING_AFTER = 3;

	/** How long one attempt holds its row; far longer than the mail timeouts (10 s each) */
	static final Duration LEASE = Duration.ofMinutes(5);

	/** Wait after the 1st, 2nd, 3rd and 4th failed attempt */
	static final List<Duration> BACKOFF = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5),
			Duration.ofMinutes(15), Duration.ofMinutes(60));

	private final JavaMailSender mailSender;

	private final EmailLog emails;

	private final OrderTicketsLoader loader;

	private final TicketTexts texts;

	private final QrCodeRenderer qr;

	private final TicketPdfRenderer pdf;

	private final OfficeAlerts alerts;

	private final OrderRepository orders;

	private final BookingProperties properties;

	private final Clock clock;

	/** Our own engine for the mail templates, so Spring Boot's (web pages) stays as it is */
	private final SpringTemplateEngine templates;

	private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

	/**
	 * Emails whose latest attempt failed since the last one that went out. Emails, not attempts:
	 * one wrong address retried five times isn't a failing mail server.
	 */
	private final Set<Long> failingSinceLastSent = ConcurrentHashMap.newKeySet();

	TicketMailer(JavaMailSender mailSender, EmailLog emails, OrderTicketsLoader loader, TicketTexts texts,
			QrCodeRenderer qr, TicketPdfRenderer pdf, OfficeAlerts alerts, OrderRepository orders,
			BookingProperties properties, MessageSource messages, Clock clock) {
		this.orders = orders;
		this.mailSender = mailSender;
		this.emails = emails;
		this.loader = loader;
		this.texts = texts;
		this.qr = qr;
		this.pdf = pdf;
		this.alerts = alerts;
		this.properties = properties;
		this.clock = clock;
		this.templates = templateEngine(messages);
	}

	private static SpringTemplateEngine templateEngine(MessageSource messages) {
		SpringTemplateEngine engine = new SpringTemplateEngine();
		engine.addTemplateResolver(resolver(TemplateMode.HTML, "*.html", 1));
		engine.addTemplateResolver(resolver(TemplateMode.TEXT, "*.txt", 2));
		engine.setTemplateEngineMessageSource(messages);
		return engine;
	}

	private static ClassLoaderTemplateResolver resolver(TemplateMode mode, String pattern, int order) {
		ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
		resolver.setPrefix("templates/mail/");
		resolver.setTemplateMode(mode);
		resolver.setResolvablePatterns(Set.of(pattern));
		resolver.setCharacterEncoding("UTF-8");
		resolver.setCheckExistence(true);
		resolver.setOrder(order);
		return resolver;
	}

	/** Sends the email in the background, now */
	public void sendSoon(long emailId) {
		executor.execute(() -> {
			try {
				deliver(emailId);
			}
			catch (RuntimeException e) {
				log.error("Ticket email {} could not be handled; the delivery job tries again", emailId, e);
			}
		});
	}

	/**
	 * One attempt at the email, if it is due and nobody else is sending it.
	 *
	 * @return whether it was sent
	 */
	public boolean deliver(long emailId) {
		LocalDateTime now = now();
		Optional<EmailLog.Claimed> claimed = emails.claim(emailId, now, now.plus(LEASE));
		if (claimed.isEmpty()) {
			return false;
		}
		EmailLog.Claimed email = claimed.get();
		OrderTickets tickets = null;
		try {
			tickets = loader.load(email.orderId());
			mailSender.send(switch (email.kind()) {
				case CANCELLATION -> composeCancellation(tickets);
				case CANCEL_CONFIRM -> composeCancelConfirm(tickets);
				case TICKETS, RESEND -> compose(tickets);
			});
			emails.sent(emailId, now());
			failingSinceLastSent.clear();
			log.info("{} of order {} emailed (attempt {})", switch (email.kind()) {
				case CANCELLATION -> "Cancellation notice";
				case CANCEL_CONFIRM -> "Cancellation confirmation";
				case TICKETS, RESEND -> "Tickets";
			}, tickets.order().publicId(), email.attempts());
			return true;
		}
		catch (MessagingException | RuntimeException e) {
			String error = (e.getClass().getSimpleName() + ": " + e.getMessage());
			error = error.length() > 1000 ? error.substring(0, 1000) : error;
			String order = tickets == null ? "#" + email.orderId() : tickets.order().publicId();
			failingSinceLastSent.add(emailId);
			int failing = failingSinceLastSent.size();
			if (failing > FAILING_AFTER) {
				alerts.ticketEmailsFailing(failing, error);
			}
			if (email.attempts() >= MAX_ATTEMPTS) {
				emails.failed(emailId, error, now());
				log.error("Email {} ({}) of order {} could not be sent after {} attempts", emailId, email.kind(), order,
						email.attempts(), e);
				OrderRepository.OrderRow row = tickets == null ? null : tickets.order();
				switch (email.kind()) {
					case CANCELLATION -> alerts.cancellationEmailFailed(order,
							row == null ? "-" : row.runId() + " " + row.travelDate() + " " + row.departureTime(),
							row == null ? "-" : row.email(), row == null ? "-" : row.phone(), email.attempts(), error);
					case CANCEL_CONFIRM -> alerts.cancelConfirmEmailFailed(order, row == null ? "-" : row.email(),
							email.attempts(), error);
					case TICKETS, RESEND -> alerts.ticketEmailFailed(order, row == null ? "-" : row.email(),
							email.attempts(), error);
				}
			}
			else {
				Duration wait = BACKOFF.get(email.attempts() - 1);
				emails.retryAt(emailId, now().plus(wait), error, now());
				log.warn("Email {} ({}) of order {} not sent (attempt {}), trying again in {}: {}", emailId,
						email.kind(), order, email.attempts(), wait, error);
			}
			return false;
		}
	}

	/** The email, ready to send */
	MimeMessage compose(OrderTickets tickets) throws MessagingException {
		MimeMessage message = mailSender.createMimeMessage();
		// UTF-8 for the subject, the sender's name and the text: they're Cyrillic
		MimeMessageHelper helper = new MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED,
				"UTF-8");
		helper.setFrom(properties.mailFrom());
		helper.setTo(tickets.order().email());
		helper.setSubject(texts.subject(tickets));
		Context context = new Context(tickets.order().locale().toLocale(), texts.emailModel(tickets));
		helper.setText(templates.process("tickets.txt", context), templates.process("tickets.html", context));
		// Inline parts go after the text
		for (TicketRepository.TicketRow ticket : tickets.tickets()) {
			helper.addInline(TicketTexts.qrContentId(ticket), new ByteArrayResource(qr.png(ticket.token())),
					"image/png");
		}
		helper.addAttachment("galeb-tickets-" + tickets.order().gatewayOrderId() + ".pdf",
				new ByteArrayResource(pdf.render(tickets)), "application/pdf");
		return message;
	}

	/** The email saying the departure is cancelled: text only, no tickets attached */
	MimeMessage composeCancellation(OrderTickets tickets) throws MessagingException {
		MimeMessage message = mailSender.createMimeMessage();
		MimeMessageHelper helper = new MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED,
				"UTF-8");
		helper.setFrom(properties.mailFrom());
		helper.setTo(tickets.order().email());
		helper.setSubject(texts.cancellationSubject(tickets));
		Context context = new Context(tickets.order().locale().toLocale(), texts.cancellationModel(tickets));
		helper.setText(templates.process("cancellation.txt", context), templates.process("cancellation.html", context));
		return message;
	}

	/** The passenger's own cancellation, confirmed with the amount to be refunded: text only */
	MimeMessage composeCancelConfirm(OrderTickets tickets) throws MessagingException {
		MimeMessage message = mailSender.createMimeMessage();
		MimeMessageHelper helper = new MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED,
				"UTF-8");
		helper.setFrom(properties.mailFrom());
		helper.setTo(tickets.order().email());
		helper.setSubject(texts.cancelConfirmSubject(tickets));
		int refund = orders.refundDue(tickets.order().id())
			.orElseThrow(() -> new IllegalStateException("Order " + tickets.order().publicId() + " has no refund due"));
		Context context = new Context(tickets.order().locale().toLocale(), texts.cancelConfirmModel(tickets, refund));
		helper.setText(templates.process("cancel-confirm.txt", context),
				templates.process("cancel-confirm.html", context));
		return message;
	}

	private LocalDateTime now() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
	}

	@PreDestroy
	void shutdown() {
		executor.close();
	}

}
