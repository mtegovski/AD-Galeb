package mk.galeb.booking.ticket;

import java.time.Duration;

import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.order.OrderRepository;
import mk.galeb.booking.order.OrderStatus;
import mk.galeb.booking.timetable.Timetable;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tickets for the customer: the order's PDF, the email again, and one ticket with its QR code.
 * The order's random public id, or the ticket's signed token, is the key: whoever has it may see
 * the ticket. A token is checked against its signature before the database is asked.
 */
@RestController
class TicketController {

	private final OrderRepository orders;

	private final TicketRepository tickets;

	private final OrderTicketsLoader loader;

	private final TicketTokenSigner signer;

	private final QrCodeRenderer qr;

	private final TicketPdfRenderer pdf;

	private final TicketResends resends;

	private final TicketTexts texts;

	TicketController(OrderRepository orders, TicketRepository tickets, OrderTicketsLoader loader,
			TicketTokenSigner signer, QrCodeRenderer qr, TicketPdfRenderer pdf, TicketResends resends,
			TicketTexts texts) {
		this.orders = orders;
		this.tickets = tickets;
		this.loader = loader;
		this.signer = signer;
		this.qr = qr;
		this.pdf = pdf;
		this.resends = resends;
		this.texts = texts;
	}

	@GetMapping("/orders/{publicId}/tickets.pdf")
	ResponseEntity<byte[]> pdf(@PathVariable String publicId) {
		OrderRepository.OrderRow order = orders.findByPublicId(publicId)
			.orElseThrow(() -> new BookingException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "No such order"));
		if (order.status() != OrderStatus.ISSUED) {
			throw new BookingException(HttpStatus.CONFLICT, "NOT_ISSUED", "The order has no tickets yet");
		}
		return ResponseEntity.ok()
			.contentType(MediaType.APPLICATION_PDF)
			.header(HttpHeaders.CONTENT_DISPOSITION,
					ContentDisposition.inline().filename("galeb-tickets-" + order.gatewayOrderId() + ".pdf").build().toString())
			.cacheControl(CacheControl.noStore())
			.body(pdf.render(loader.load(order)));
	}

	@PostMapping("/orders/{publicId}/resend")
	ResponseEntity<Void> resend(@PathVariable String publicId) {
		resends.resend(publicId);
		return ResponseEntity.accepted().build();
	}

	@GetMapping("/tickets/{token}")
	ResponseEntity<TicketView> ticket(@PathVariable String token) {
		TicketRepository.TicketRow ticket = find(token);
		OrderRepository.OrderRow order = orders.findById(ticket.orderId()).orElseThrow();
		OrderTickets.Trip trip = loader.trip(order);
		TicketView.Boarding boarding = trip.boarding() == null ? null
				: new TicketView.Boarding(trip.boarding().lat(), trip.boarding().lng(), trip.boardingLabel(),
						trip.mapUrl());
		TicketView view = new TicketView(ticket.ticketNo(), ticket.name(), ticket.type(), ticket.fare(),
				ticket.priceMkd(), ticket.status(), ticket.returnValidUntil(), order.runId(),
				Timetable.OHRID, order.toCity(), trip.fromCity(), trip.toCity(),
				order.travelDate(), order.departureTime(),
				trip.arrivalTime() == null ? null : trip.arrivalTime().format(TicketTexts.TIME),
				trip.arrivalTime() == null ? null : trip.arrivalDayOffset(), boarding, order.locale(),
				texts.qrUrl(ticket.token()));
		// The ticket can be voided: don't let a browser keep an old answer
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view);
	}

	@GetMapping("/tickets/{token}/qr.png")
	ResponseEntity<byte[]> qrCode(@PathVariable String token) {
		TicketRepository.TicketRow ticket = find(token);
		return ResponseEntity.ok()
			.contentType(MediaType.IMAGE_PNG)
			.cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate())
			.body(qr.png(ticket.token()));
	}

	/** Forged and unknown tokens get the same answer */
	private TicketRepository.TicketRow find(String token) {
		if (!signer.isGenuine(token)) {
			throw ticketNotFound();
		}
		return tickets.byToken(token).orElseThrow(TicketController::ticketNotFound);
	}

	private static BookingException ticketNotFound() {
		return new BookingException(HttpStatus.NOT_FOUND, "TICKET_NOT_FOUND", "No such ticket");
	}

}
