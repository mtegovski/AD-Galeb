package mk.galeb.booking.ticket;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;
import mk.galeb.booking.common.SiteLocale;
import mk.galeb.booking.config.BookingProperties;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Words, numbers and links for the ticket email and PDF, in the order's language. Dates use a
 * fixed pattern (20.12.2026), because the JDK's mk and sr formats differ between versions.
 */
@Component
public class TicketTexts {

	static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

	static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

	private final MessageSource messages;

	private final BookingProperties properties;

	TicketTexts(MessageSource messages, BookingProperties properties) {
		this.messages = messages;
		this.properties = properties;
	}

	public String message(SiteLocale locale, String key, Object... args) {
		return messages.getMessage(key, args, locale.toLocale());
	}

	public String subject(OrderTickets tickets) {
		OrderTickets.Trip trip = tickets.trip();
		return message(tickets.order().locale(), "mail.subject", trip.fromCity(), trip.toCity(),
				trip.date().format(DATE), trip.departureTime().format(TIME));
	}

	/** The subject of the email saying the departure is cancelled */
	public String cancellationSubject(OrderTickets tickets) {
		OrderTickets.Trip trip = tickets.trip();
		return message(tickets.order().locale(), "cancel.subject", trip.fromCity(), trip.toCity(),
				trip.date().format(DATE), trip.departureTime().format(TIME));
	}

	public String type(SiteLocale locale, PassengerType type) {
		return message(locale, "ticket.type." + type.code());
	}

	public String fare(SiteLocale locale, TicketRepository.TicketRow ticket) {
		return ticket.fare() == FareType.RETURN && ticket.returnValidUntil() != null
				? message(locale, "ticket.fare.return", ticket.returnValidUntil().format(DATE))
				: message(locale, "ticket.fare." + ticket.fare().code());
	}

	/** "7.050 ден." in Macedonian and Serbian, "7,050 MKD" in English */
	public String money(SiteLocale locale, int amountMkd) {
		String digits = Integer.toString(amountMkd);
		StringBuilder grouped = new StringBuilder();
		for (int i = 0; i < digits.length(); i++) {
			if (i > 0 && (digits.length() - i) % 3 == 0) {
				grouped.append(locale == SiteLocale.EN ? ',' : '.');
			}
			grouped.append(digits.charAt(i));
		}
		return grouped + " " + message(locale, "currency");
	}

	/** Student and child tickets are checked against an ID */
	public static boolean needsId(PassengerType type) {
		return type != PassengerType.ADULT;
	}

	/** The inline image's Content-ID for a ticket's QR code: plain characters only */
	public static String qrContentId(TicketRepository.TicketRow ticket) {
		return "qr-" + ticket.ticketNo();
	}

	/** The result page, which shows the order's tickets */
	public String ordersPage(OrderTickets tickets) {
		return site(tickets.order().locale(), "/book/result").queryParam("order", tickets.order().publicId())
			.build()
			.encode()
			.toUriString();
	}

	/** The page that shows one ticket with its QR code, for a phone */
	public String ticketPage(SiteLocale locale, String token) {
		return site(locale, "/ticket").queryParam("t", token).build().encode().toUriString();
	}

	public String pdfUrl(String publicId) {
		return UriComponentsBuilder.fromUri(properties.publicApiUrl())
			.path("/orders/{publicId}/tickets.pdf")
			.buildAndExpand(publicId)
			.encode()
			.toUriString();
	}

	public String qrUrl(String token) {
		return UriComponentsBuilder.fromUri(properties.publicApiUrl())
			.path("/tickets/{token}/qr.png")
			.buildAndExpand(token)
			.encode()
			.toUriString();
	}

	/** What the email templates show; plain maps, so the templates need no Java types */
	Map<String, Object> emailModel(OrderTickets tickets) {
		SiteLocale locale = tickets.order().locale();
		OrderTickets.Trip trip = tickets.trip();
		Map<String, Object> model = new LinkedHashMap<>();
		model.put("lang", locale.code());
		model.put("subject", subject(tickets));
		model.put("reference", tickets.order().gatewayOrderId());
		model.put("fromCity", trip.fromCity());
		model.put("toCity", trip.toCity());
		model.put("date", trip.date().format(DATE));
		model.put("departureTime", trip.departureTime().format(TIME));
		model.put("arrivalTime", trip.arrivalTime() == null ? null : trip.arrivalTime().format(TIME));
		model.put("nextDay", trip.arrivalDayOffset() > 0);
		model.put("boardingLabel", trip.boardingLabel());
		model.put("mapUrl", trip.mapUrl());
		model.put("total", money(locale, tickets.order().amountMkd()));
		model.put("bankRef", tickets.order().gatewayRef());
		model.put("ordersPage", ordersPage(tickets));
		model.put("pdfUrl", pdfUrl(tickets.order().publicId()));
		model.put("termsUrl", site(locale, "/terms").toUriString());
		model.put("refundsUrl", site(locale, "/refunds").toUriString());
		boolean anyNeedsId = false;
		List<Map<String, Object>> rows = new ArrayList<>();
		for (TicketRepository.TicketRow ticket : tickets.tickets()) {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("cid", qrContentId(ticket));
			row.put("ticketNo", ticket.ticketNo());
			row.put("name", ticket.name());
			row.put("type", type(locale, ticket.type()));
			row.put("fare", fare(locale, ticket));
			row.put("price", money(locale, ticket.priceMkd()));
			row.put("needsId", needsId(ticket.type()));
			row.put("viewUrl", ticketPage(locale, ticket.token()));
			anyNeedsId |= needsId(ticket.type());
			rows.add(row);
		}
		model.put("tickets", rows);
		model.put("anyNeedsId", anyNeedsId);
		model.put("anyReturn", tickets.tickets().stream().anyMatch(t -> t.fare() == FareType.RETURN));
		return model;
	}

	/** What the cancellation email shows: the departure, the amount, the booking number */
	public String cancelConfirmSubject(OrderTickets tickets) {
		OrderTickets.Trip trip = tickets.trip();
		return message(tickets.order().locale(), "selfcancel.subject", trip.fromCity(), trip.toCity(),
				trip.date().format(DATE), trip.departureTime().format(TIME));
	}

	/** @param refundMkd what the office refunds: the price less the cancellation fee */
	Map<String, Object> cancelConfirmModel(OrderTickets tickets, int refundMkd) {
		SiteLocale locale = tickets.order().locale();
		OrderTickets.Trip trip = tickets.trip();
		Map<String, Object> model = new LinkedHashMap<>();
		model.put("lang", locale.code());
		model.put("subject", cancelConfirmSubject(tickets));
		model.put("reference", tickets.order().gatewayOrderId());
		model.put("fromCity", trip.fromCity());
		model.put("toCity", trip.toCity());
		model.put("date", trip.date().format(DATE));
		model.put("departureTime", trip.departureTime().format(TIME));
		model.put("passengers", tickets.order().seats());
		model.put("total", money(locale, tickets.order().amountMkd()));
		model.put("refund", money(locale, refundMkd));
		model.put("refundsUrl", site(locale, "/refunds").toUriString());
		return model;
	}

	Map<String, Object> cancellationModel(OrderTickets tickets) {
		SiteLocale locale = tickets.order().locale();
		OrderTickets.Trip trip = tickets.trip();
		Map<String, Object> model = new LinkedHashMap<>();
		model.put("lang", locale.code());
		model.put("subject", cancellationSubject(tickets));
		model.put("reference", tickets.order().gatewayOrderId());
		model.put("fromCity", trip.fromCity());
		model.put("toCity", trip.toCity());
		model.put("date", trip.date().format(DATE));
		model.put("departureTime", trip.departureTime().format(TIME));
		model.put("total", money(locale, tickets.order().amountMkd()));
		model.put("passengers", tickets.order().seats());
		model.put("refundsUrl", site(locale, "/refunds").toUriString());
		return model;
	}

	private UriComponentsBuilder site(SiteLocale locale, String path) {
		return UriComponentsBuilder.fromUri(properties.publicSiteUrl()).path("/" + locale.code() + path);
	}

}
