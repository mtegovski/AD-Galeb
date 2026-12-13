package mk.galeb.booking.order;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

import mk.galeb.booking.booking.BookingRules;
import mk.galeb.booking.booking.Departure;
import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.quota.QuotaService;
import mk.galeb.booking.ticket.EmailLog;
import mk.galeb.booking.ticket.TicketRepository;
import mk.galeb.booking.ticket.TicketTexts;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** The order's status for the result page, which asks every few seconds until it is final. */
@RestController
class OrderQueryController {

	private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

	private final OrderRepository orders;

	private final BookingRules rules;

	private final TicketRepository tickets;

	private final EmailLog emails;

	private final TicketTexts texts;

	private final QuotaService quota;

	private final SelfCancellation cancellations;

	OrderQueryController(OrderRepository orders, BookingRules rules, TicketRepository tickets, EmailLog emails,
			TicketTexts texts, QuotaService quota, SelfCancellation cancellations) {
		this.cancellations = cancellations;
		this.orders = orders;
		this.rules = rules;
		this.tickets = tickets;
		this.emails = emails;
		this.texts = texts;
		this.quota = quota;
	}

	/** The random public id is the key to the order: whoever has it may see it */
	@GetMapping("/orders/{publicId}")
	OrderView order(@PathVariable String publicId) {
		OrderRepository.OrderRow order = orders.findByPublicId(publicId)
			.orElseThrow(() -> new BookingException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "No such order"));

		String arrivalTime = null;
		Integer arrivalDayOffset = null;
		try {
			Departure departure = rules.departure(order.runId(), order.toCity(), order.travelDate());
			arrivalTime = departure.arrivalTime().format(HH_MM);
			arrivalDayOffset = departure.arrivalDayOffset();
		}
		catch (BookingException timetableChanged) {
			// The order still stands; only the arrival time can't be shown
		}

		boolean issued = order.status() == OrderStatus.ISSUED;
		boolean departureCancelled = quota.cancelled(order.runId(), order.travelDate());
		return new OrderView(order.status(), order.runId(), order.toCity(), order.travelDate(),
				order.departureTime(), arrivalTime, arrivalDayOffset, order.amountMkd(), maskEmail(order.email()),
				order.status() == OrderStatus.PENDING ? order.heldUntil().toInstant(ZoneOffset.UTC) : null,
				departureCancelled, cancellations.offer(order, departureCancelled),
				order.status() == OrderStatus.REFUND_DUE ? orders.refundDue(order.id()).orElse(0) : null,
				orders.passengers(order.id())
					.stream()
					.map(p -> new OrderView.Passenger(p.name(), p.type(), p.fare(), p.priceMkd()))
					.toList(),
				emails.latestStatus(order.id()).map(Enum::name).orElse(null), issued ? ticketsOf(order) : null,
				issued ? texts.pdfUrl(order.publicId()) : null);
	}

	private List<OrderView.Ticket> ticketsOf(OrderRepository.OrderRow order) {
		return tickets.ofOrder(order.id())
			.stream()
			.map(t -> new OrderView.Ticket(t.ticketNo(), t.name(), t.type(), t.fare(), t.returnValidUntil(),
					texts.qrUrl(t.token()), texts.ticketPage(order.locale(), t.token())))
			.toList();
	}

	/** "customer@example.com" → "c••••••r@example.com": enough to recognise, not to harvest */
	static String maskEmail(String email) {
		int at = email.lastIndexOf('@');
		if (at < 1) {
			return "•••";
		}
		String local = email.substring(0, at);
		String hidden = local.length() <= 2 ? local.charAt(0) + "•"
				: local.charAt(0) + "•".repeat(local.length() - 2) + local.charAt(local.length() - 1);
		return hidden + email.substring(at);
	}

}
