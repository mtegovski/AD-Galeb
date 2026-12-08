package mk.galeb.booking.ticket;

import java.time.LocalTime;
import java.util.Optional;

import mk.galeb.booking.booking.BookingRules;
import mk.galeb.booking.booking.Departure;
import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.SiteLocale;
import mk.galeb.booking.order.OrderRepository;
import mk.galeb.booking.timetable.BoardingPoint;
import mk.galeb.booking.timetable.Timetable;
import org.springframework.stereotype.Component;

/** Gathers an order's tickets and trip details for the email, the PDF and the ticket pages. */
@Component
public class OrderTicketsLoader {

	private final OrderRepository orders;

	private final TicketRepository tickets;

	private final BookingRules rules;

	private final Timetable timetable;

	OrderTicketsLoader(OrderRepository orders, TicketRepository tickets, BookingRules rules, Timetable timetable) {
		this.orders = orders;
		this.tickets = tickets;
		this.rules = rules;
		this.timetable = timetable;
	}

	public OrderTickets load(long orderId) {
		OrderRepository.OrderRow order = orders.findById(orderId)
			.orElseThrow(() -> new IllegalStateException("No order " + orderId));
		return load(order);
	}

	public OrderTickets load(OrderRepository.OrderRow order) {
		return new OrderTickets(order, trip(order), tickets.ofOrder(order.id()));
	}

	public OrderTickets.Trip trip(OrderRepository.OrderRow order) {
		SiteLocale locale = order.locale();
		LocalTime arrival = null;
		int dayOffset = 0;
		try {
			Departure departure = rules.departure(order.runId(), order.toCity(), order.travelDate());
			arrival = departure.arrivalTime();
			dayOffset = departure.arrivalDayOffset();
		}
		catch (BookingException timetableChanged) {
			// The tickets still stand; only the arrival time can't be shown
		}
		Optional<BoardingPoint> boarding = timetable.ohridBoarding();
		return new OrderTickets.Trip(timetable.cityName(Timetable.OHRID, locale),
				timetable.cityName(order.toCity(), locale), order.travelDate(), LocalTime.parse(order.departureTime()),
				arrival, dayOffset, boarding.orElse(null),
				boarding.map(BoardingPoint::label).map(label -> label.in(locale)).orElse(null));
	}

}
