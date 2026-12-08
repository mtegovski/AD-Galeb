package mk.galeb.booking.ticket;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import mk.galeb.booking.order.OrderRepository;
import mk.galeb.booking.timetable.BoardingPoint;

/**
 * An issued order with its tickets and trip, in the order's language: what the email, the PDF and
 * the ticket pages show.
 */
public record OrderTickets(OrderRepository.OrderRow order, Trip trip, List<TicketRepository.TicketRow> tickets) {

	/**
	 * @param arrivalTime      null if the departure is no longer in the timetable
	 * @param arrivalDayOffset days after departure (0 or 1)
	 * @param boarding         where to board in Ohrid; null until the company confirms it
	 * @param boardingLabel    the boarding point's name, or null
	 */
	public record Trip(String fromCity, String toCity, LocalDate date, LocalTime departureTime, LocalTime arrivalTime,
			int arrivalDayOffset, BoardingPoint boarding, String boardingLabel) {

		/** Google Maps link to the boarding point, or null */
		public String mapUrl() {
			return boarding == null ? null
					: "https://www.google.com/maps/search/?api=1&query=%s,%s".formatted(boarding.lat(), boarding.lng());
		}

	}

}
